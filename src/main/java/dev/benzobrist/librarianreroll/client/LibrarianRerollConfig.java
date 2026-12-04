package dev.benzobrist.librarianreroll.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** {@code config/librarian-reroll.json}: the target list, the bot's pacing, and the seed and last position per server. */
public final class LibrarianRerollConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("librarian-reroll");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("librarian-reroll.json");
	/** Where the config lived when the mod was called Villageroll Reroller; moved to {@link #PATH} on first load. */
	private static final Path OLD_PATH = FabricLoader.getInstance().getConfigDir().resolve("villageroll.json");

	public static final class ServerEntry {
		public String seed = "";
		/** The index of the next roll when last synced, or -1. */
		public long nextRoll = -1;
	}

	/** One book the bot stops on. */
	public static final class TargetEntry {
		public String enchantment = "minecraft:mending";
		public int minLevel = 1;
		public int maxPrice = 64;

		public TargetEntry() {
		}

		public TargetEntry(String enchantment, int minLevel, int maxPrice) {
			this.enchantment = enchantment;
			this.minLevel = minLevel;
			this.maxPrice = maxPrice;
		}
	}

	/** The bot stops on the first reroll that matches any of these. */
	public List<TargetEntry> targets = new ArrayList<>();
	/** What the menu's add-target row last had picked. */
	public TargetEntry editor = new TargetEntry();
	/** The single target from before the target list; moved into {@link #targets} on load. */
	public @Nullable String targetEnchantment;
	public @Nullable Integer targetMinLevel;
	public @Nullable Integer targetMaxPrice;
	/** Ticks between the bot's actions. The villager's own AI is the slow part; this just avoids spamming. */
	public int actionDelayTicks = 2;
	/** The bot won't use an axe with this much durability left or less: it pauses until you swap or repair it. */
	public int minToolDurability = 10;
	/** The bot stops after this many rerolls without a match, as a safety net. */
	public int maxRerolls = 2000;
	public Map<String, ServerEntry> servers = new HashMap<>();

	private static LibrarianRerollConfig instance;

	public static LibrarianRerollConfig get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	private static LibrarianRerollConfig load() {
		if (!Files.exists(PATH) && Files.exists(OLD_PATH)) {
			try {
				Files.move(OLD_PATH, PATH);
			} catch (IOException e) {
				LOGGER.warn("Couldn't move {} to {}", OLD_PATH, PATH, e);
			}
		}
		if (Files.exists(PATH)) {
			try (Reader reader = Files.newBufferedReader(PATH)) {
				LibrarianRerollConfig config = parse(reader);
				if (config != null) {
					return config;
				}
			} catch (IOException | JsonParseException e) {
				LOGGER.warn("Couldn't read {}, using defaults", PATH, e);
			}
		}
		return new LibrarianRerollConfig();
	}

	/** Reads a config, filling in anything missing and moving an old single target into the list. */
	public static @Nullable LibrarianRerollConfig parse(Reader reader) {
		LibrarianRerollConfig config = GSON.fromJson(reader, LibrarianRerollConfig.class);
		if (config == null) {
			return null;
		}
		if (config.servers == null) {
			config.servers = new HashMap<>();
		}
		if (config.targets == null) {
			config.targets = new ArrayList<>();
		}
		if (config.editor == null) {
			config.editor = new TargetEntry();
		}
		// Gson leaves the field defaults in place, so an old config arrives with an empty list, not a missing one.
		if (config.targetEnchantment != null) {
			int minLevel = config.targetMinLevel == null ? 1 : config.targetMinLevel;
			int maxPrice = config.targetMaxPrice == null ? 64 : config.targetMaxPrice;
			if (config.targets.isEmpty()) {
				config.targets.add(new TargetEntry(config.targetEnchantment, minLevel, maxPrice));
			}
			config.editor = new TargetEntry(config.targetEnchantment, minLevel, maxPrice);
		}
		config.targetEnchantment = null;
		config.targetMinLevel = null;
		config.targetMaxPrice = null;
		return config;
	}

	public void save() {
		try {
			Files.createDirectories(PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(PATH)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			LOGGER.warn("Couldn't write {}", PATH, e);
		}
	}

	public ServerEntry server(String address) {
		return this.servers.computeIfAbsent(address, a -> new ServerEntry());
	}
}
