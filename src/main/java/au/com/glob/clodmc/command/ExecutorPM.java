package au.com.glob.clodmc.command;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** command executor for player-only commands with item material argument */
@FunctionalInterface
@NullMarked
public non-sealed interface ExecutorPM extends Executor {
  void accept(Player player, @Nullable Material arg1) throws CommandError;
}
