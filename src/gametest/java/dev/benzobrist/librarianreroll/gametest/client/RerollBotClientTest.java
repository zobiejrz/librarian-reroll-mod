package dev.benzobrist.librarianreroll.gametest.client;

import dev.benzobrist.librarianreroll.client.LibrarianRerollClient;
import dev.benzobrist.librarianreroll.client.PredictorState;
import com.mojang.blaze3d.platform.InputConstants;
import dev.benzobrist.librarianreroll.client.RerollBot;
import dev.benzobrist.librarianreroll.client.TargetList;
import dev.benzobrist.librarianreroll.client.LibrarianRerollConfig;
import dev.benzobrist.librarianreroll.client.LibrarianRerollScreen;
import dev.benzobrist.librarianreroll.predict.LibrarianOffer;
import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LibrarianSequence;
import dev.benzobrist.librarianreroll.predict.SequenceTracker;
import dev.benzobrist.librarianreroll.predict.Target;
import dev.benzobrist.librarianreroll.predict.TradeRng;
import dev.benzobrist.librarianreroll.predict.TradeTable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The bot end to end in a real client, against a villager in a one-block cell next to a lectern spot:
 * pick a book a few rolls ahead from the prediction, start the bot, and check it stops on exactly the
 * predicted reroll. Once in singleplayer (live state) and once on a dedicated server, where the client
 * only has the seed and has to find its place from what it observes.
 */
public final class RerollBotClientTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("librarian-reroll-gametest");
	private static final int Y = 100;
	private static final int BOT_TIMEOUT = 20 * 240;

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			buildCell(singleplayer.getServer());
			singleplayer.getConnection().waitForChunksRender();
			context.waitTicks(20);
			context.runOnClient(PredictorState::refreshLive);
			context.waitFor(client -> PredictorState.tracker().mode() == SequenceTracker.Mode.LIVE && PredictorState.tracker().cursorIndex() >= 0);
			opensWithMenuKey(context);
			addsTargetThroughMenu(context);
			Plan plan = context.computeOnClient(client -> plan(PredictorState.tracker().cursor(), 2));
			context.runOnClient(client -> TargetList.set(plan.targets()));
			context.setScreen(LibrarianRerollScreen::new);
			context.waitTicks(5);
			context.takeScreenshot("librarian_reroll_menu_singleplayer");
			context.setScreen(() -> null);
			runBot(context, plan, "singleplayer");
			pausesOnWornAxe(context, singleplayer.getServer());
		}

		// A dedicated server only starts once its EULA is accepted: eula=true in build/run/clientGameTest/eula.txt.
		if (!eulaAccepted()) {
			LOGGER.warn("Skipping the dedicated server half: build/run/clientGameTest/eula.txt doesn't say eula=true");
			return;
		}
		Properties properties = new Properties();
		properties.setProperty("level-type", "minecraft:flat");
		properties.setProperty("generate-structures", "false");
		properties.setProperty("level-seed", "8848607748424184544");
		try (TestDedicatedServerContext server = context.worldBuilder().createServer(properties);
				TestDedicatedServerConnection connection = server.connect()) {
			buildCell(server);
			connection.waitForChunksRender();
			context.waitTicks(20);
			long seed = server.computeOnServer(s -> s.overworld().getSeed());
			context.runOnClient(client -> PredictorState.setSeedText(Long.toString(seed)));
			// Nothing has rolled on this server yet, so roll 0 is where it is; the client still has to find that out.
			Plan plan = context.computeOnClient(client -> plan(TradeRng.forSequence(seed, LibrarianSequence.SEQUENCE_ID), 3));
			context.runOnClient(client -> TargetList.set(plan.targets()));
			runBot(context, plan, "server");
			String tracked = context.computeOnClient(client -> PredictorState.tracker().mode() + " " + PredictorState.tracker().cursorIndex());
			if (!tracked.equals("SYNCED " + plan.rerolls())) {
				throw new AssertionError("server: tracker ended at " + tracked + ", expected SYNCED " + plan.rerolls());
			}
			context.setScreen(LibrarianRerollScreen::new);
			context.waitTicks(5);
			context.takeScreenshot("librarian_reroll_menu_server");
			context.setScreen(() -> null);
		}
	}

	/** Our own key, or Zobrist Radial's if the test is run with it (J is the default of both), and its name in our texts. */
	private static void opensWithMenuKey(ClientGameTestContext context) {
		boolean radial = FabricLoader.getInstance().isModLoaded("zobrist-radial");
		boolean ownKey = context.computeOnClient(client -> KeyMapping.get("key.librarian-reroll.menu") != null);
		if (ownKey == radial) {
			throw new AssertionError("own key registered: " + ownKey + ", Zobrist Radial loaded: " + radial);
		}
		context.getInput().pressKey(InputConstants.KEY_J);
		context.waitTicks(3);
		if (!context.computeOnClient(client -> client.gui.screen() instanceof LibrarianRerollScreen)) {
			throw new AssertionError("the menu key didn't open the menu");
		}
		context.setScreen(() -> null);
		context.waitTicks(2);
		String text = context.computeOnClient(client -> Component.translatable("librarian-reroll.bot.paused_no_targets", LibrarianRerollClient.menuKey()).getString());
		if (!text.equals("Paused: the target list is empty. Add a target, then press Resume in the menu (J).")) {
			throw new AssertionError("wrong key in: " + text);
		}
	}

	private static boolean eulaAccepted() {
		try {
			return Files.readString(Path.of("eula.txt")).contains("eula=true");
		} catch (IOException e) {
			return false;
		}
	}

	/**
	 * Uses the menu with the mouse and keyboard: open the enchantment dropdown, type "u" to jump to
	 * Unbreaking, Enter, open the level dropdown (which now offers I to III), go down to III, Enter, Add.
	 */
	private static void addsTargetThroughMenu(ClientGameTestContext context) {
		context.runOnClient(client -> {
			TargetList.set(List.of());
			LibrarianRerollConfig.get().editor = new LibrarianRerollConfig.TargetEntry("minecraft:mending", 1, 64);
		});
		context.setScreen(LibrarianRerollScreen::new);
		context.waitTicks(2);
		clickDropdown(context, 0);
		context.waitTicks(2);
		context.takeScreenshot("librarian_reroll_dropdown_enchantment");
		context.getInput().typeChars("u");
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTicks(2);
		clickDropdown(context, 1);
		context.waitTicks(2);
		context.takeScreenshot("librarian_reroll_dropdown_level");
		context.getInput().pressKey(InputConstants.KEY_DOWN);
		context.getInput().pressKey(InputConstants.KEY_DOWN);
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTicks(2);
		context.clickScreenButton("librarian-reroll.menu.add");
		context.waitTicks(2);
		List<Target> added = context.computeOnClient(client -> TargetList.get());
		context.setScreen(() -> null);
		if (!added.equals(List.of(new Target(Identifier.withDefaultNamespace("unbreaking"), 3, 64)))) {
			throw new AssertionError("menu added " + added + ", expected Unbreaking III for up to 64");
		}
	}

	/** Clicks the {@code n}th dropdown button (the ones labelled with ▼) in the open screen. */
	private static void clickDropdown(ClientGameTestContext context, int n) {
		double[] at = context.computeOnClient(client -> {
			List<AbstractWidget> dropdowns = client.gui.screen().children().stream()
					.filter(child -> child instanceof AbstractWidget widget && widget.getMessage().getString().endsWith("▼"))
					.map(AbstractWidget.class::cast)
					.toList();
			AbstractWidget widget = dropdowns.get(n);
			double scale = (double) client.getWindow().getScreenWidth() / client.getWindow().getGuiScaledWidth();
			return new double[]{(widget.getX() + widget.getWidth() / 2.0) * scale, (widget.getY() + widget.getHeight() / 2.0) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
	}

	private record Plan(List<Target> targets, int rerolls) {
	}

	/**
	 * Two targets: the first book at least {@code minOffset} rolls ahead and a different book after it,
	 * listed later one first, and how many rerolls reach whichever comes up first.
	 */
	private static Plan plan(TradeRng from, int minOffset) {
		TradeTable table = PredictorState.tracker().table();
		List<LibrarianRoll> rolls = LibrarianSequence.upcoming(from, 0, table, 100);
		Target first = null;
		for (int offset = minOffset; offset < rolls.size(); offset++) {
			LibrarianRoll roll = rolls.get(offset);
			LibrarianOffer book = roll.first().isBook() ? roll.first() : roll.second().isBook() ? roll.second() : null;
			if (book == null || first != null && book.enchantment().id().equals(first.enchantment())) {
				continue;
			}
			Target target = new Target(book.enchantment().id(), book.level(), book.price());
			if (first == null) {
				first = target;
				continue;
			}
			List<Target> targets = List.of(target, first);
			long soonest = targets.stream().mapToLong(t -> LibrarianSequence.findNext(from, table, t, 100).offset()).min().orElseThrow();
			return new Plan(targets, (int) soonest + 1);
		}
		throw new AssertionError("not two books in 100 rolls");
	}

	private static void runBot(ClientGameTestContext context, Plan plan, String label) {
		context.runOnClient(RerollBot::start);
		if (!context.computeOnClient(client -> RerollBot.isRunning())) {
			throw new AssertionError(label + ": the bot didn't start");
		}
		context.waitTicks(60);
		context.takeScreenshot("librarian_reroll_running_" + label);
		context.waitFor(client -> !RerollBot.isRunning(), BOT_TIMEOUT);
		// The last check: the observer (what multiplayer syncing runs on) saw the same fresh roll the bot did.
		String result = context.computeOnClient(client -> RerollBot.rerolls() + " "
				+ (RerollBot.lastRoll() != null && plan.targets().stream().anyMatch(RerollBot.lastRoll()::matches)) + " "
				+ (PredictorState.lastRoll() != null && RerollBot.lastRoll() != null
						&& PredictorState.lastRoll().encode() == RerollBot.lastRoll().encode()));
		context.takeScreenshot("librarian_reroll_found_" + label);
		if (!result.equals(plan.rerolls() + " true true")) {
			throw new AssertionError(label + ": expected the target after " + plan.rerolls() + " rerolls, got " + result);
		}
		context.runOnClient(client -> client.player.closeContainer());
	}

	/**
	 * An axe with 11 durability left breaks the lectern once, down to 10 (the default floor), and the
	 * bot pauses rather than use it again. With a fresh axe added, Resume carries on using that one.
	 */
	private static void pausesOnWornAxe(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("clear @a");
		server.runCommand("give @a minecraft:diamond_axe[minecraft:damage=1550]");
		// Less than a full stack: a broken lectern that doesn't fit would take the slot the fresh axe goes in below.
		server.runCommand("give @a minecraft:lectern 32");
		server.runCommand("tp @a 0.5 " + Y + " 0.5 0 58");
		context.waitTicks(5);
		// Mending is never under 10 emeralds, so this runs until something else stops it.
		Target never = new Target(Identifier.withDefaultNamespace("mending"), 1, 1);
		context.runOnClient(client -> TargetList.set(List.of(never)));
		context.runOnClient(RerollBot::start);
		context.waitFor(client -> RerollBot.isPaused(), BOT_TIMEOUT);
		String paused = context.computeOnClient(client -> RerollBot.isRunning() + " " + RerollBot.rerolls() + " " + durability(client, 0));
		if (!paused.equals("true 1 10")) {
			throw new AssertionError("worn axe: expected a pause after 1 reroll with 10 durability left, got " + paused);
		}
		context.takeScreenshot("librarian_reroll_paused_hud");
		context.setScreen(LibrarianRerollScreen::new);
		context.waitTicks(5);
		context.takeScreenshot("librarian_reroll_paused_menu");
		context.setScreen(() -> null);

		server.runCommand("give @a minecraft:diamond_axe");
		context.waitTicks(5);
		context.runOnClient(RerollBot::resume);
		context.waitFor(client -> RerollBot.rerolls() >= 2 || !RerollBot.isRunning(), BOT_TIMEOUT);
		String resumed = context.computeOnClient(client -> RerollBot.isRunning() + " " + RerollBot.isPaused() + " "
				+ durability(client, 0) + " " + client.player.getInventory().getItem(2).getDamageValue());
		context.runOnClient(client -> RerollBot.stop(client, null));
		if (!resumed.equals("true false 10 1")) {
			throw new AssertionError("after resume: expected the fresh axe to take over, got " + resumed);
		}
	}

	private static int durability(Minecraft client, int slot) {
		ItemStack stack = client.player.getInventory().getItem(slot);
		return stack.getMaxDamage() - stack.getDamageValue();
	}

	/** A villager boxed in at (0, Y, 2), the lectern spot at (0, Y, 1), and the player in front of it. */
	private static void buildCell(TestServerContext server) {
		server.runCommand("fill -4 " + (Y - 1) + " -4 4 " + (Y - 1) + " 5 minecraft:smooth_stone");
		server.runCommand("fill -4 " + Y + " -4 4 " + (Y + 4) + " 5 minecraft:air");
		for (String glass : new String[]{"-1 0 2", "-1 1 2", "1 0 2", "1 1 2", "0 0 3", "0 1 3", "0 2 2", "0 1 1"}) {
			String[] xyz = glass.split(" ");
			server.runCommand("setblock " + xyz[0] + " " + (Y + Integer.parseInt(xyz[1])) + " " + xyz[2] + " minecraft:glass");
		}
		server.runCommand("summon minecraft:villager 0.5 " + Y + " 2.5");
		server.runCommand("time set noon");
		server.runCommand("gamemode survival @a");
		server.runCommand("clear @a");
		server.runCommand("give @a minecraft:diamond_axe");
		server.runCommand("give @a minecraft:lectern 64");
		// Facing south, looking down at the top of the floor block under the lectern spot.
		server.runCommand("tp @a 0.5 " + Y + " 0.5 0 58");
	}
}
