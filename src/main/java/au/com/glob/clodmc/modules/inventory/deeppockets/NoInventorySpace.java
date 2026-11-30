package au.com.glob.clodmc.modules.inventory.deeppockets;

import org.jspecify.annotations.NullMarked;

/** inventory full exception */
@NullMarked
public class NoInventorySpace extends DeepPocketsException {
  public NoInventorySpace() {
    super("No free inventory space");
  }
}
