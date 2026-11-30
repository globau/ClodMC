package au.com.glob.clodmc.command;

import au.com.glob.clodmc.ClodMC;
import au.com.glob.clodmc.util.Chat;
import au.com.glob.clodmc.util.Logger;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Builder for creating type-safe Bukkit commands with automatic argument parsing.
 *
 * <p>The command framework uses a type-safe executor pattern where different executor interfaces
 * correspond to different command signatures. Interface names use letter codes:
 *
 * <ul>
 *   <li>E - either player or console sender
 *   <li>P - player argument
 *   <li>S - string argument
 *   <li>M - item material argument (eg. "stone" or "minecraft:stone")
 * </ul>
 *
 * <p>Executor types combine these codes to define command signatures (e.g., ExecutorEPS = either
 * sender + player argument + string argument).
 *
 * <p>Arguments are automatically parsed and validated. Player arguments resolve player names to
 * Player objects, with automatic error handling for unknown players. String arguments are extracted
 * from command arguments and can be null if not provided.
 *
 * <p>All commands are automatically registered with error handling, usage message display, and
 * permission checking.
 */
@NullMarked
@SuppressWarnings({"UnusedReturnValue", "SameParameterValue"})
public final class CommandBuilder {
  private final String name;
  private @Nullable String usage;
  private @Nullable String description;
  private @Nullable Executor executor;
  private @Nullable Completor completor;
  private @Nullable String permission;

  private static final List<CommandBuilder> builders = new ArrayList<>();

  // completes item names for the first argument, namespaced only if the prefix includes a namespace
  public static final CompletorS ITEM_COMPLETOR =
      (final CommandSender _, final List<String> args) -> {
        if (args.size() > 1) {
          return List.of();
        }
        final String prefix = args.isEmpty() ? "" : args.getFirst().toLowerCase(Locale.ROOT);
        final boolean namespaced = prefix.contains(":");
        return Arrays.stream(Material.values())
            .filter(CommandBuilder::isItem)
            .map(
                (Material material) ->
                    namespaced ? material.getKey().toString() : material.getKey().getKey())
            .filter((String name) -> name.startsWith(prefix))
            .toList();
      };

  private CommandBuilder(final String name) {
    this.name = name;
  }

  // create new command builder with given name
  public static CommandBuilder build(final String name) {
    final CommandBuilder builder = new CommandBuilder(name);
    builders.add(builder);
    return builder;
  }

  // register all built commands with bukkit
  public static void registerBuilders() {
    for (final CommandBuilder builder : builders) {
      builder.register();
    }
    builders.clear();
  }

  // set command usage string
  public CommandBuilder usage(final String usage) {
    this.usage = usage;
    return this;
  }

  // set command description
  public CommandBuilder description(final String description) {
    this.description = description;
    return this;
  }

  // set required permission to run this command
  public CommandBuilder requires(final String permission) {
    this.permission = permission;
    return this;
  }

  // set executor for player-only commands
  public CommandBuilder executor(final ExecutorP executor) {
    this.executor = executor;
    return this;
  }

  // set executor for player commands with string argument
  public CommandBuilder executor(final ExecutorPS executor) {
    this.executor = executor;
    return this;
  }

  // set executor for player commands with item material argument
  public CommandBuilder executor(final ExecutorPM executor) {
    this.executor = executor;
    return this;
  }

  // set executor for commands accepting any sender with string argument
  public CommandBuilder executor(final ExecutorES executor) {
    this.executor = executor;
    return this;
  }

  // set executor for commands accepting any sender with two string arguments
  public CommandBuilder executor(final ExecutorESS executor) {
    this.executor = executor;
    return this;
  }

  // set executor for commands accepting any sender with player argument
  public CommandBuilder executor(final ExecutorEP executor) {
    this.executor = executor;
    return this;
  }

  // set executor for commands accepting any sender with player and string arguments
  public CommandBuilder executor(final ExecutorEPS executor) {
    this.executor = executor;
    return this;
  }

  // set executor for commands accepting any sender with string and player arguments
  public CommandBuilder executor(final ExecutorESP executor) {
    this.executor = executor;
    return this;
  }

  // set executor for commands accepting any sender with no arguments
  public CommandBuilder executor(final ExecutorE executor) {
    this.executor = executor;
    return this;
  }

  // set tab completion handler for player commands
  public CommandBuilder completor(final CompletorP completor) {
    this.completor = completor;
    return this;
  }

  // set tab completion handler for commands with sender
  public CommandBuilder completor(final CompletorS completor) {
    this.completor = completor;
    return this;
  }

  // register command with bukkit command map
  private void register() {
    if (this.description == null || this.executor == null) {
      throw new RuntimeException("incomplete command: %s".formatted(this.name));
    }

    if (this.usage == null) {
      this.usage = "/%s".formatted(this.name);
    }

    final BasicCommand cmd =
        new BasicCommand() {
          @Override
          public void execute(final CommandSourceStack commandSourceStack, final String[] args) {
            final CommandBuilder that = CommandBuilder.this;
            if (that.executor == null) {
              return;
            }

            final CommandSender sender =
                Objects.requireNonNullElse(
                    commandSourceStack.getExecutor(), commandSourceStack.getSender());
            assert sender != null;

            try {
              switch (that.executor) {
                case final ExecutorP executorP -> executorP.accept(toPlayer(sender));
                case final ExecutorE executorE -> executorE.accept(new EitherCommandSender(sender));
                case final ExecutorEP executorEP ->
                    executorEP.accept(new EitherCommandSender(sender), argToPlayer(args, 0));
                case final ExecutorEPS executorEPS ->
                    executorEPS.accept(
                        new EitherCommandSender(sender),
                        argToPlayer(args, 0),
                        argToString(args, 1));
                case final ExecutorES executorES ->
                    executorES.accept(new EitherCommandSender(sender), argToString(args, 0));
                case final ExecutorPS executorPS ->
                    executorPS.accept(toPlayer(sender), argToString(args, 0));
                case final ExecutorPM executorPM ->
                    executorPM.accept(toPlayer(sender), argToMaterial(args, 0));
                case final ExecutorESS executorESS ->
                    executorESS.accept(
                        new EitherCommandSender(sender),
                        argToString(args, 0),
                        argToString(args, 1));
                case final ExecutorESP executorESP ->
                    executorESP.accept(
                        new EitherCommandSender(sender),
                        argToString(args, 0),
                        argToPlayer(args, 1));
              }
            } catch (final CommandUsageError e) {
              Chat.error(sender, "usage: %s".formatted(that.usage));
            } catch (final CommandError e) {
              Chat.error(sender, Objects.requireNonNullElse(e.getMessage(), "Internal Error"));
            } catch (final Throwable e) {
              final String message =
                  e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
              Chat.error(sender, "Internal command error: %s".formatted(message));
              Logger.exception(e);
            }
          }

          @Override
          public Collection<String> suggest(
              final CommandSourceStack commandSourceStack, final String[] args) {
            final CommandBuilder that = CommandBuilder.this;
            if (that.completor == null) {
              return List.of();
            }

            final CommandSender sender =
                Objects.requireNonNullElse(
                    commandSourceStack.getExecutor(), commandSourceStack.getSender());
            assert sender != null;

            final List<String> argsList = new ArrayList<>(List.of(args));
            return switch (that.completor) {
              case final CompletorP completorP -> completorP.accept(toPlayer(sender), argsList);
              case final CompletorS completorS -> completorS.accept(sender, argsList);
            };
          }

          @Override
          public @Nullable String permission() {
            return CommandBuilder.this.permission;
          }
        };
    ClodMC.instance.registerCommand(this.name, cmd);
  }

  // convert command sender to player with permission checks
  private static Player toPlayer(final CommandSender sender) throws CommandError {
    if (!(sender instanceof final Player player)) {
      throw new CommandError("This command can only be run by a player");
    }
    return player;
  }

  // parse player argument from command args
  private static @Nullable Player argToPlayer(final String[] args, final int index) {
    if (args.length - 1 < index || args[index].isEmpty()) {
      return null;
    }
    final Player player = Bukkit.getPlayerExact(args[index]);
    if (player == null) {
      throw new CommandError("Unknown player: %s".formatted(args[index]));
    }
    return player;
  }

  // parse item material argument from command args, with or without the minecraft namespace
  private static @Nullable Material argToMaterial(final String[] args, final int index) {
    if (args.length - 1 < index || args[index].isEmpty()) {
      return null;
    }
    final Material material = Material.matchMaterial(args[index]);
    if (material == null || !isItem(material)) {
      throw new CommandError("Unknown item: %s".formatted(args[index]));
    }
    return material;
  }

  private static boolean isItem(final Material material) {
    return !material.isLegacy() && material.isItem() && !material.isAir();
  }

  // parse string argument from command args
  private static @Nullable String argToString(final String[] args, final int index) {
    if (args.length - 1 < index || args[index].isEmpty()) {
      return null;
    }
    return args[index];
  }
}
