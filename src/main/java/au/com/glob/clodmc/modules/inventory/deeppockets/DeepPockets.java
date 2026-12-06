package au.com.glob.clodmc.modules.inventory.deeppockets;

import au.com.glob.clodmc.annotations.Audience;
import au.com.glob.clodmc.annotations.Doc;
import au.com.glob.clodmc.command.CommandBuilder;
import au.com.glob.clodmc.command.CommandUsageError;
import au.com.glob.clodmc.modules.Module;
import au.com.glob.clodmc.util.Chat;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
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

    // find shulkers of any colour, keyed by player slot
    final Map<Integer, ShulkerBox> shulkers = new TreeMap<>();
    for (final Material shulkerMaterial : Tag.SHULKER_BOXES.getValues()) {
      for (final Map.Entry<Integer, ? extends ItemStack> entry :
          playerInventory.all(shulkerMaterial).entrySet()) {
        if (entry.getValue().getItemMeta() instanceof final BlockStateMeta blockStateMeta
            && blockStateMeta.getBlockState() instanceof final ShulkerBox shulker) {
          shulkers.put(entry.getKey(), shulker);
        }
      }
    }

    // find the largest stack of the target material across all shulkers
    @Nullable ShulkerItemStack largestShulkerStack = null;
    for (final Map.Entry<Integer, ShulkerBox> shulkerEntry : shulkers.entrySet()) {
      for (final Map.Entry<Integer, ? extends ItemStack> entry :
          shulkerEntry.getValue().getInventory().all(targetMaterial).entrySet()) {
        final int amount = entry.getValue().getAmount();
        if (largestShulkerStack == null || amount > largestShulkerStack.amount) {
          largestShulkerStack = new ShulkerItemStack(shulkerEntry.getKey(), entry.getKey(), amount);
        }
      }
    }
    if (largestShulkerStack == null) {
      throw new NoMatchingMaterial(targetMaterial);
    }
    int sourcePlayerSlot = largestShulkerStack.playerSlot;
    final int sourceShulkerSlot = largestShulkerStack.shulkerSlot;
    final Inventory sourceInventory =
        Objects.requireNonNull(shulkers.get(sourcePlayerSlot)).getInventory();
    final ItemStack pickedItemStack = sourceInventory.getItem(sourceShulkerSlot);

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
      final ShulkerBox movedShulker = shulkers.remove(targetSlot);
      if (movedShulker != null) {
        shulkers.put(emptySlot, movedShulker);
      }
      if (sourcePlayerSlot == targetSlot) {
        sourcePlayerSlot = emptySlot;
      }

      targetItemStack = null;
    }

    // replace target slot with stack from inside the shulker
    playerInventory.setItem(targetSlot, pickedItemStack);
    sourceInventory.clear(sourceShulkerSlot);
    final Set<Integer> modifiedPlayerSlots = new HashSet<>();
    modifiedPlayerSlots.add(sourcePlayerSlot);

    // place the now-replaced target stack into a shulker
    if (targetItemStack != null && !targetItemStack.isEmpty()) {
      stashItemStack(
          shulkers,
          targetItemStack.clone(),
          sourcePlayerSlot,
          sourceShulkerSlot,
          modifiedPlayerSlots);
    }

    // write back changed shulkers
    for (final int playerSlot : modifiedPlayerSlots) {
      final ItemStack playerItemStack = Objects.requireNonNull(playerInventory.getItem(playerSlot));
      final BlockStateMeta playerBlockStateMeta = (BlockStateMeta) playerItemStack.getItemMeta();
      playerBlockStateMeta.setBlockState(Objects.requireNonNull(shulkers.get(playerSlot)));
      playerItemStack.setItemMeta(playerBlockStateMeta);
      playerInventory.setItem(playerSlot, playerItemStack);
    }

    // select the target in the hotbar
    playerInventory.setHeldItemSlot(targetSlot);
  }

  // top up partial stacks of the same item in any shulker, then use an empty slot in a shulker
  // already holding the material, otherwise fall back to the slot the picked stack came from
  private static void stashItemStack(
      final Map<Integer, ShulkerBox> shulkers,
      final ItemStack itemStack,
      final int fallbackPlayerSlot,
      final int fallbackShulkerSlot,
      final Set<Integer> modifiedPlayerSlots) {
    for (final Map.Entry<Integer, ShulkerBox> entry : shulkers.entrySet()) {
      final Inventory inventory = entry.getValue().getInventory();
      for (int slot = 0; slot < inventory.getSize(); slot++) {
        final ItemStack existing = inventory.getItem(slot);
        if (existing == null || !existing.isSimilar(itemStack)) {
          continue;
        }
        final int transfer =
            Math.min(existing.getMaxStackSize() - existing.getAmount(), itemStack.getAmount());
        if (transfer <= 0) {
          continue;
        }
        existing.setAmount(existing.getAmount() + transfer);
        inventory.setItem(slot, existing);
        itemStack.setAmount(itemStack.getAmount() - transfer);
        modifiedPlayerSlots.add(entry.getKey());
        if (itemStack.isEmpty()) {
          return;
        }
      }
    }

    for (final Map.Entry<Integer, ShulkerBox> entry : shulkers.entrySet()) {
      final Inventory inventory = entry.getValue().getInventory();
      if (!inventory.contains(itemStack.getType())) {
        continue;
      }
      final int emptySlot = inventory.firstEmpty();
      if (emptySlot != -1) {
        inventory.setItem(emptySlot, itemStack);
        modifiedPlayerSlots.add(entry.getKey());
        return;
      }
    }

    Objects.requireNonNull(shulkers.get(fallbackPlayerSlot))
        .getInventory()
        .setItem(fallbackShulkerSlot, itemStack);
    modifiedPlayerSlots.add(fallbackPlayerSlot);
  }

  private static void playFailureSound(final Player player) {
    player.playSound(player, Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, 0.5f, 0.5f);
  }
}
