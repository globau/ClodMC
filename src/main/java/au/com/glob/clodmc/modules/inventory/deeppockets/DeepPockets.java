package au.com.glob.clodmc.modules.inventory.deeppockets;

import au.com.glob.clodmc.annotations.Audience;
import au.com.glob.clodmc.annotations.Doc;
import au.com.glob.clodmc.command.CommandBuilder;
import au.com.glob.clodmc.command.CommandUsageError;
import au.com.glob.clodmc.modules.Module;
import au.com.glob.clodmc.util.Chat;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@Doc(
    audience = Audience.PLAYER,
    title = "Deep Pockets",
    description = "When picking blocks, look inside held shulker boxes too")
@NullMarked
public class DeepPockets extends Module implements Listener {
  private static final int HOTBAR_SIZE = 9;

  public DeepPockets() {
    CommandBuilder.build("pick")
        .usage("/pick <item>")
        .description("Select an item from your inventory or shulker boxes into your hotbar")
        .completor(CommandBuilder.ITEM_COMPLETOR)
        .executor(
            (final Player player, final @Nullable Material material) -> {
              if (material == null) {
                throw new CommandUsageError();
              }

              final PlayerInventory playerInventory = player.getInventory();

              // first try to find in player's inv
              final int sourceSlot = findSlot(playerInventory, material);

              if (sourceSlot != -1) {
                // found in hotbar
                if (sourceSlot < HOTBAR_SIZE) {
                  playerInventory.setHeldItemSlot(sourceSlot);
                  return;
                }

                // found in inventory
                final int targetSlot = suitableHotbarSlot(playerInventory);
                final ItemStack targetItemStack = playerInventory.getItem(targetSlot);
                playerInventory.setItem(targetSlot, playerInventory.getItem(sourceSlot));
                playerInventory.setItem(sourceSlot, targetItemStack);
                playerInventory.setHeldItemSlot(targetSlot);

              } else {
                // check shulkers
                try {
                  this.pickMaterial(player, material, suitableHotbarSlot(playerInventory));
                } catch (final DeepPocketsException e) {
                  Chat.error(player, e.getMessage());
                }
              }
            });
  }

  // search shulker boxes when picking items from inventory
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onPlayerPickItem(final PlayerPickItemEvent event) {
    final Player player = event.getPlayer();

    // nothing to do if the item is readily available, or the player isn't in survival mode
    if (event.getSourceSlot() != -1 || !player.getGameMode().equals(GameMode.SURVIVAL)) {
      return;
    }

    try {
      this.pickMaterial(player, event.getItem().getType(), event.getTargetSlot());
    } catch (final DeepPocketsException _) {
      playFailureSound(player);
    }

    // cancel the event as we've handled it
    event.setCancelled(true);
  }

  // first storage slot holding a plain stack of the material, or -1
  private static int findSlot(final PlayerInventory playerInventory, final Material material) {
    final ItemStack plainItemStack = new ItemStack(material);
    final @Nullable ItemStack[] contents = playerInventory.getStorageContents();
    for (int slot = 0; slot < contents.length; slot++) {
      if (plainItemStack.isSimilar(contents[slot])) {
        return slot;
      }
    }
    return -1;
  }

  // hotbar slot to pick into: first empty, then first unenchanted, starting from the held slot
  private static int suitableHotbarSlot(final PlayerInventory playerInventory) {
    final int heldSlot = playerInventory.getHeldItemSlot();
    for (int i = 0; i < HOTBAR_SIZE; i++) {
      final int slot = (heldSlot + i) % HOTBAR_SIZE;
      final ItemStack itemStack = playerInventory.getItem(slot);
      if (itemStack == null || itemStack.isEmpty()) {
        return slot;
      }
    }
    for (int i = 0; i < HOTBAR_SIZE; i++) {
      final int slot = (heldSlot + i) % HOTBAR_SIZE;
      final ItemStack itemStack = playerInventory.getItem(slot);
      if (itemStack == null || itemStack.getEnchantments().isEmpty()) {
        return slot;
      }
    }
    return heldSlot;
  }

  private static void pickMaterial(
      final Player player, final Material targetMaterial, final int targetSlot)
      throws NoMatchingMaterial, NoInventorySpace {
    final PlayerInventory playerInventory = player.getInventory();

    // find slots with shulkers of any colour
    final List<Integer> playerSlots = new ArrayList<>();
    for (final Material shulkerMaterial : Tag.SHULKER_BOXES.getValues()) {
      final HashMap<Integer, ? extends ItemStack> shulkers = playerInventory.all(shulkerMaterial);
      playerSlots.addAll(shulkers.keySet());
    }
    Collections.sort(playerSlots);

    // search for shulkers holding the target item
    final List<ShulkerItemStack> shulkerItemStacks = new ArrayList<>();
    for (final int playerSlot : playerSlots) {
      // sanity check and cast
      final ItemStack playerItemStack = playerInventory.getItem(playerSlot);
      if (playerItemStack == null
          || !(playerItemStack.getItemMeta() instanceof final BlockStateMeta playerBlockStateMeta)
          || !(playerBlockStateMeta.getBlockState() instanceof final ShulkerBox shulker)) {
        continue;
      }

      // find matching items inside shulker
      final Inventory shulkerInventory = shulker.getInventory();
      shulkerInventory.all(targetMaterial).entrySet().stream()
          .map(
              (Map.Entry<Integer, ? extends ItemStack> entry) ->
                  new ShulkerItemStack(playerSlot, entry.getKey(), entry.getValue().getAmount()))
          .forEach(shulkerItemStacks::add);
    }

    // no matches
    if (shulkerItemStacks.isEmpty()) {
      throw new NoMatchingMaterial(targetMaterial);
    }

    // find the largest stack across all shulkers
    final ShulkerItemStack largestShulkerStack =
        shulkerItemStacks.stream()
            .max(Comparator.comparingInt((ShulkerItemStack itemStack) -> itemStack.amount))
            .orElse(null);
    int playerSlot = largestShulkerStack.playerSlot;
    final int shulkerSlot = largestShulkerStack.shulkerSlot;

    // grab stacks
    final ItemStack playerItemStack = playerInventory.getItem(playerSlot);
    final BlockStateMeta playerBlockStateMeta =
        (BlockStateMeta) Objects.requireNonNull(playerItemStack).getItemMeta();
    final ShulkerBox shulker = (ShulkerBox) playerBlockStateMeta.getBlockState();
    final ItemStack shulkerItemStack = shulker.getInventory().getItem(shulkerSlot);

    // get itemstack from target slot
    ItemStack targetItemStack = playerInventory.getItem(targetSlot);

    // if shulker is in the target slot, we need to move the shulker
    // to an empty slot - both to avoid the source shulker, and putting
    // a shulker into another shulker
    if (targetItemStack != null && Tag.SHULKER_BOXES.isTagged(targetItemStack.getType())) {
      final int emptySlot = playerInventory.firstEmpty();

      // full inventory; failure
      if (emptySlot == -1) {
        throw new NoInventorySpace();
      }

      // move shulker into empty slot
      playerInventory.setItem(emptySlot, targetItemStack);
      playerInventory.clear(targetSlot);

      // only update source location if we moved the source shulker
      if (playerSlot == targetSlot) {
        playerSlot = emptySlot;
      }

      targetItemStack = null;
    }

    // replace target slot with stack from inside the shulker
    playerInventory.setItem(targetSlot, shulkerItemStack);

    // place the now-replaced target stack into the shulker
    if (targetItemStack == null) {
      shulker.getInventory().clear(shulkerSlot);
    } else {
      shulker.getInventory().setItem(shulkerSlot, targetItemStack);
    }
    playerBlockStateMeta.setBlockState(shulker);
    playerItemStack.setItemMeta(playerBlockStateMeta);
    playerInventory.setItem(playerSlot, playerItemStack);

    // select the target in the hotbar
    playerInventory.setHeldItemSlot(targetSlot);
  }

  private static void playFailureSound(final Player player) {
    player.playSound(player, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, 0.5f, 0.5f);
  }
}
