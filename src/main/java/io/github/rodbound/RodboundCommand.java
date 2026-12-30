package io.github.rodbound;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Operator-only.
 * <pre>
 * /rodbound                           show the settings
 * /rodbound pearlradius [1-128]       blocks from the plate searched for an ender pearl (default 16)
 * /rodbound combatcooldown [time]     e.g. 15m, 90s, 1h30m; a bare number is minutes; 0 turns combat off
 * /rodbound combat clear &lt;players&gt;   take players out of combat
 * </pre>
 */
public final class RodboundCommand {
	/** A full day; anything longer is almost certainly a typo. */
	static final int MAX_COOLDOWN_TICKS = 24 * 60 * 60 * 20;
	private static final Pattern PART = Pattern.compile("(\\d+)([hms])");
	private static final DynamicCommandExceptionType BAD_TIME = new DynamicCommandExceptionType(
			text -> Component.literal("Not a valid time: " + text + " (try 15m, 90s or 1h30m, up to 24h)"));

	private RodboundCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("rodbound")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.executes(RodboundCommand::show)
				.then(Commands.literal("pearlradius")
						.executes(RodboundCommand::show)
						.then(Commands.argument("blocks", IntegerArgumentType.integer(RodboundState.MIN_PEARL_RADIUS, RodboundState.MAX_PEARL_RADIUS))
								.executes(RodboundCommand::setRadius)))
				.then(Commands.literal("combatcooldown")
						.executes(RodboundCommand::show)
						.then(Commands.argument("time", StringArgumentType.word())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(new String[] {"15m", "5m", "30s", "1h", "0"}, builder))
								.executes(RodboundCommand::setCooldown)))
				.then(Commands.literal("combat").then(Commands.literal("clear")
						.then(Commands.argument("players", EntityArgument.players()).executes(RodboundCommand::clearCombat)))));
	}

	private static int show(CommandContext<CommandSourceStack> ctx) {
		MinecraftServer server = ctx.getSource().getServer();
		RodboundState state = RodboundState.get(server);
		int r = state.pearlRadius();
		String cooldown = state.combatTicks() == 0 ? "off" : Combat.format(state.combatTicks());
		ctx.getSource().sendSuccess(() -> Component.literal("Rodbound: pearl check radius " + r + " blocks, combat cooldown "
				+ cooldown + ", " + Combat.inCombatCount(server) + " player(s) in combat"), false);
		return r;
	}

	private static int setRadius(CommandContext<CommandSourceStack> ctx) {
		int r = IntegerArgumentType.getInteger(ctx, "blocks");
		RodboundState.get(ctx.getSource().getServer()).setPearlRadius(r);
		ctx.getSource().sendSuccess(() -> Component.literal("Pearl check radius set to " + r + " blocks"
				+ ". It applies to newly linked rods; existing redstone-machine links switch over if a pearl turns up in range."), true);
		return r;
	}

	private static int setCooldown(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		String text = StringArgumentType.getString(ctx, "time");
		int ticks = parseTime(text);
		if (ticks < 0) {
			throw BAD_TIME.create(text);
		}
		MinecraftServer server = ctx.getSource().getServer();
		RodboundState.get(server).setCombatTicks(ticks);
		Combat.capTo(server, ticks);
		ctx.getSource().sendSuccess(() -> Component.literal(ticks == 0
				? "Combat cooldown turned off. Nobody is in combat now."
				: "Combat cooldown set to " + Combat.format(ticks) + ". Players already in combat keep the shorter of their remaining time and this."), true);
		return ticks / 20;
	}

	private static int clearCombat(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "players");
		for (ServerPlayer player : players) {
			Combat.clear(ctx.getSource().getServer(), player.getUUID());
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Took " + players.size() + " player(s) out of combat"), true);
		return players.size();
	}

	/** @return ticks, or -1 if the text isn't a time. "15m", "90s", "1h30m", or a bare number of minutes. */
	static int parseTime(String text) {
		String t = text.toLowerCase(java.util.Locale.ROOT);
		long seconds = 0;
		if (t.matches("\\d{1,6}")) {
			seconds = Long.parseLong(t) * 60;
		} else {
			Matcher m = PART.matcher(t);
			int end = 0;
			while (m.find() && m.start() == end) {
				long n = Long.parseLong(m.group(1).length() > 7 ? "99999999" : m.group(1));
				seconds += n * switch (m.group(2)) {
					case "h" -> 3600;
					case "m" -> 60;
					default -> 1;
				};
				end = m.end();
			}
			if (end == 0 || end != t.length()) {
				return -1;
			}
		}
		long ticks = seconds * 20;
		return ticks > MAX_COOLDOWN_TICKS ? -1 : (int) ticks;
	}
}
