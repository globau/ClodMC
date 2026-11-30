package au.com.glob.clodmc.modules.inventory.deeppockets;

import org.jspecify.annotations.NullMarked;

/** base exception class for DeepPockets */
@NullMarked
public class DeepPocketsException extends Exception {
  public DeepPocketsException(final String message) {
    super(message);
  }
}
