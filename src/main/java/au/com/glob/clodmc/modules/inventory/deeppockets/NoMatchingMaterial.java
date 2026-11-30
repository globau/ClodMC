package au.com.glob.clodmc.modules.inventory.deeppockets;

import org.bukkit.Material;
import org.jspecify.annotations.NullMarked;

/** material not found exception */
@NullMarked
public class NoMatchingMaterial extends DeepPocketsException {
  public NoMatchingMaterial(final Material material) {
    super(String.format("You aren't holding %s", material.getKey().getKey()));
  }
}
