package dev.benzobrist.librarianreroll.client;

import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LiveSequence;
import dev.benzobrist.librarianreroll.predict.OfferReader;
import dev.benzobrist.librarianreroll.predict.SequenceTracker;
import dev.benzobrist.librarianreroll.predict.TradeTable;
import it.unimi.dsi.fastutil.ints.Int2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.OptionalLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.jspecify.annotations.Nullable;

/**
 * The client's side of prediction: owns the {@link SequenceTracker}, feeds it the integrated server's
 * live state in singleplayer or the saved seed on a server, and records every freshly rolled Librarian
 * whose trade menu opens, whether the bot or the player opened it.
 */
public final class PredictorState {
	private static final ExecutorService SEARCH = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "Librarian Reroll search");
		thread.setDaemon(true);
		return thread;
	});
	private static final int LIVE_REFRESH_TICKS = 20;
	private static final double WATCH_RANGE = 32.0;

	private static SequenceTracker tracker;
	/** Villagers near the player and whether each was a Librarian last tick. */
	private static final Int2BooleanOpenHashMap librarians = new Int2BooleanOpenHashMap();
	/** Villagers seen becoming a Librarian whose new offers haven't been read yet. */
	private static final IntOpenHashSet freshlyRolled = new IntOpenHashSet();
	private static int lastInteractedVillager = -1;
	private static int lastReadContainer = -1;
	private static @Nullable String serverKey;
	private static int ticks;
	private static @Nullable LibrarianRoll lastRoll;
	private static SequenceTracker.@Nullable Observation lastObservation;

	private PredictorState() {
	}

	public static SequenceTracker tracker() {
		if (tracker == null) {
			tracker = new SequenceTracker(SEARCH, Minecraft.getInstance());
		}
		return tracker;
	}

	public static void onJoin(Minecraft minecraft) {
		tracker().reset();
		librarians.clear();
		freshlyRolled.clear();
		lastInteractedVillager = -1;
		lastReadContainer = -1;
		lastRoll = null;
		lastObservation = null;
		ensureTable(minecraft);
		if (minecraft.hasSingleplayerServer()) {
			serverKey = null;
			refreshLive(minecraft);
			return;
		}
		ServerData server = minecraft.getCurrentServer();
		serverKey = server != null ? server.ip : "unknown";
		LibrarianRerollConfig.ServerEntry entry = LibrarianRerollConfig.get().server(serverKey);
		OptionalLong seed = parseSeed(entry.seed);
		if (seed.isPresent()) {
			tracker().setSeed(seed.getAsLong(), entry.nextRoll);
		}
	}

	public static void onDisconnect() {
		savePosition();
		serverKey = null;
		tracker().reset();
	}

	private static void ensureTable(Minecraft minecraft) {
		if (tracker().table() == null && minecraft.level != null) {
			tracker().setTable(TradeTable.fromRegistries(minecraft.level.registryAccess()).orElse(null));
		}
	}

	public static boolean isSingleplayer() {
		return serverKey == null && Minecraft.getInstance().hasSingleplayerServer();
	}

	/** The seed text saved for this server, for the menu's seed box. */
	public static String savedSeedText() {
		return serverKey == null ? "" : LibrarianRerollConfig.get().server(serverKey).seed;
	}

	public static OptionalLong parseSeed(String text) {
		return text == null ? OptionalLong.empty() : WorldOptions.parseSeed(text.trim());
	}

	/** The seed box changed (multiplayer only). */
	public static void setSeedText(String text) {
		if (serverKey == null) {
			return;
		}
		LibrarianRerollConfig.ServerEntry entry = LibrarianRerollConfig.get().server(serverKey);
		if (text.equals(entry.seed)) {
			return;
		}
		// Saved when the menu closes.
		entry.seed = text;
		entry.nextRoll = -1;
		OptionalLong seed = parseSeed(text);
		if (seed.isPresent()) {
			tracker().setSeed(seed.getAsLong(), -1);
		} else {
			tracker().clearSeed();
		}
	}

	private static void savePosition() {
		if (serverKey == null || tracker == null) {
			return;
		}
		SequenceTracker.Mode mode = tracker.mode();
		if (mode == SequenceTracker.Mode.SYNCED || mode == SequenceTracker.Mode.UNVERIFIED) {
			LibrarianRerollConfig.get().server(serverKey).nextRoll = tracker.cursorIndex();
			LibrarianRerollConfig.get().save();
		}
	}

	/** Trade Rebalance replaces the novice Librarian trades; predictions don't apply with it on. */
	public static boolean tradeRebalanceEnabled() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.level != null && minecraft.level.enabledFeatures().contains(FeatureFlags.TRADE_REBALANCE);
	}

	/** Asks the integrated server for the sequence's current state; the answer arrives on a later tick. */
	public static void refreshLive(Minecraft minecraft) {
		IntegratedServer server = minecraft.getSingleplayerServer();
		if (server == null) {
			return;
		}
		server.submit(() -> LiveSequence.read(server)).thenAcceptAsync(snapshot -> {
			if (isSingleplayer()) {
				snapshot.ifPresent(tracker()::setLive);
			}
		}, minecraft);
	}

	public static void noteInteraction(int entityId) {
		lastInteractedVillager = entityId;
	}

	public static @Nullable LibrarianRoll lastRoll() {
		return lastRoll;
	}

	public static SequenceTracker.@Nullable Observation lastObservation() {
		return lastObservation;
	}

	public static void tick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null) {
			return;
		}
		ensureTable(minecraft);
		if (isSingleplayer() && ++ticks % LIVE_REFRESH_TICKS == 0) {
			refreshLive(minecraft);
		}
		watchVillagers(minecraft, player);
		if (minecraft.gui.screen() instanceof MerchantScreen screen) {
			readMenu(minecraft, screen.getMenu());
		}
	}

	private static void watchVillagers(Minecraft minecraft, LocalPlayer player) {
		Int2BooleanOpenHashMap seen = new Int2BooleanOpenHashMap();
		for (Villager villager : minecraft.level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(WATCH_RANGE))) {
			boolean librarian = villager.getVillagerData().profession().is(VillagerProfession.LIBRARIAN);
			int id = villager.getId();
			if (librarian && librarians.containsKey(id) && !librarians.get(id)) {
				freshlyRolled.add(id);
			}
			seen.put(id, librarian);
		}
		librarians.clear();
		librarians.putAll(seen);
	}

	private static void readMenu(Minecraft minecraft, MerchantMenu menu) {
		if (menu.containerId == lastReadContainer || menu.getOffers().isEmpty()) {
			return;
		}
		lastReadContainer = menu.containerId;
		TradeTable table = tracker().table();
		if (table == null || menu.getTraderLevel() != 1 || menu.getTraderXp() != 0) {
			return;
		}
		LibrarianRoll roll = OfferReader.read(menu.getOffers(), table);
		// Only a roll seen happening counts: reopening a menu, or a villager that was already a
		// Librarian when it came into view, could be from anywhere in the sequence.
		if (roll == null || !freshlyRolled.remove(lastInteractedVillager)) {
			return;
		}
		lastRoll = roll;
		lastObservation = tracker().observe(roll);
		if (isSingleplayer()) {
			refreshLive(minecraft);
		} else if (lastObservation == SequenceTracker.Observation.MATCHED) {
			savePosition();
		}
	}
}
