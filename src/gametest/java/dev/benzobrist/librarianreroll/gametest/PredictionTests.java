package dev.benzobrist.librarianreroll.gametest;

import dev.benzobrist.librarianreroll.client.LibrarianRerollConfig;
import dev.benzobrist.librarianreroll.predict.LibrarianOffer;
import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LibrarianSequence;
import dev.benzobrist.librarianreroll.predict.LiveSequence;
import dev.benzobrist.librarianreroll.predict.OfferReader;
import dev.benzobrist.librarianreroll.predict.SequenceTracker;
import dev.benzobrist.librarianreroll.predict.Target;
import dev.benzobrist.librarianreroll.predict.TradeRng;
import dev.benzobrist.librarianreroll.predict.TradeTable;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;

/**
 * Rolls real Librarians on a server and checks every offer against the predictor: enchantment, level,
 * base price and menu order, for enough rolls to cover every branch of the generator many times.
 */
public class PredictionTests {
	private static final int ROLLS = 300;

	@GameTest
	public void predictsLiveSequence(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		TradeTable table = TradeTable.fromRegistries(server.registryAccess()).orElseThrow();
		LiveSequence.Snapshot before = LiveSequence.read(server).orElseThrow();
		List<LibrarianRoll> predicted = LibrarianSequence.upcoming(before.current(), 0, table, ROLLS);
		checkRolls(helper, table, predicted);

		LiveSequence.Snapshot after = LiveSequence.read(server).orElseThrow();
		long moved = LibrarianSequence.distance(before.current(), after.current(), table, ROLLS * 2);
		check(helper, moved == ROLLS, "live sequence moved " + moved + " rolls, expected " + ROLLS);
		check(helper, LibrarianSequence.distance(after.fresh(), after.current(), table, 10_000_000) >= ROLLS,
				"live sequence not reachable from the seed's roll 0");
		helper.succeed();
	}

	/** The multiplayer path: nothing but the world seed. */
	@GameTest
	public void predictsFromSeed(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		long seed = server.overworld().getSeed();
		server.getRandomSequences().reset(LibrarianSequence.SEQUENCE_ID, seed);
		TradeTable table = TradeTable.fromRegistries(server.registryAccess()).orElseThrow();
		TradeRng fromSeed = TradeRng.forSequence(seed, LibrarianSequence.SEQUENCE_ID);
		check(helper, LiveSequence.read(server).orElseThrow().current().sameState(fromSeed), "reset sequence differs from the seed's");
		checkRolls(helper, table, LibrarianSequence.upcoming(fromSeed, 0, table, ROLLS));
		helper.succeed();
	}

	/**
	 * villageroll.com's published validation fixture: 26 consecutive rolls recorded in real 26.1.2/26.2
	 * gameplay from roll 0 of seed 8848607748424184544 (villageroll.com/data/librarian-validation.json).
	 */
	@GameTest
	public void matchesVillagerollGameplayFixture(GameTestHelper helper) {
		String[] recorded = {
				"power 3 34 / bookshelf", "paper / efficiency 1 11", "feather_falling 1 18 / paper", "bookshelf / paper",
				"piercing 3 13 / bookshelf", "punch 1 19 / bookshelf", "paper / loyalty 1 5", "paper / piercing 3 13",
				"bookshelf / silk_touch 1 14", "paper / bookshelf", "bookshelf / blast_protection 2 11",
				"blast_protection 3 25 / paper", "bookshelf / paper", "bookshelf / infinity 1 8", "mending 1 20 / bookshelf",
				"paper / bookshelf", "bookshelf / loyalty 2 26", "lunge 1 15 / paper", "aqua_affinity 1 18 / bookshelf",
				"smite 4 43 / bookshelf", "bookshelf / power 1 9", "bookshelf / fortune 3 23", "paper / frost_walker 1 32",
				"paper / bookshelf", "infinity 1 6 / bookshelf", "bookshelf / paper"
		};
		TradeTable table = TradeTable.fromRegistries(helper.getLevel().registryAccess()).orElseThrow();
		TradeRng start = TradeRng.forSequence(8848607748424184544L, LibrarianSequence.SEQUENCE_ID);
		List<LibrarianRoll> predicted = LibrarianSequence.upcoming(start, 0, table, recorded.length);
		for (int i = 0; i < recorded.length; i++) {
			String actual = describe(predicted.get(i).first()) + " / " + describe(predicted.get(i).second());
			check(helper, actual.equals(recorded[i]), "roll " + i + ": predicted " + actual + ", recorded " + recorded[i]);
		}
		helper.succeed();
	}

	private static String describe(LibrarianOffer offer) {
		return switch (offer.kind()) {
			case PAPER -> "paper";
			case BOOKSHELF -> "bookshelf";
			case BOOK -> offer.enchantment().id().getPath() + " " + offer.level() + " " + offer.price();
		};
	}

	/** One pass over several targets finds the same first hits as searching for each on its own. */
	@GameTest
	public void findsEachTargetInOnePass(GameTestHelper helper) {
		TradeTable table = TradeTable.fromRegistries(helper.getLevel().registryAccess()).orElseThrow();
		TradeRng start = TradeRng.forSequence(8848607748424184544L, LibrarianSequence.SEQUENCE_ID);
		List<Target> targets = List.of(
				new Target(Identifier.withDefaultNamespace("mending"), 1, 20),
				new Target(Identifier.withDefaultNamespace("unbreaking"), 3, 30),
				new Target(Identifier.withDefaultNamespace("sharpness"), 5, 17),
				new Target(Identifier.withDefaultNamespace("mending"), 1, 1),
				new Target(Identifier.withDefaultNamespace("not_an_enchantment"), 1, 64));
		LibrarianSequence.Hit[] each = LibrarianSequence.findNextEach(start, table, targets, 200_000);
		for (int i = 0; i < targets.size(); i++) {
			LibrarianSequence.Hit alone = LibrarianSequence.findNext(start, table, targets.get(i), 200_000);
			check(helper, java.util.Objects.equals(each[i], alone), targets.get(i) + ": together " + each[i] + ", alone " + alone);
		}
		check(helper, each[0] != null && each[0].offset() == 14, "Mending ≤ 20 should be roll 14 of this seed, got " + each[0]);
		check(helper, each[3] == null && each[4] == null, "impossible targets were found");
		helper.succeed();
	}

	/** A config from before the target list keeps its target, as the list's only entry and in the add row. */
	@GameTest
	public void migratesSingleTargetConfig(GameTestHelper helper) {
		String old = """
				{"targetEnchantment": "minecraft:protection", "targetMinLevel": 4, "targetMaxPrice": 64,
				 "actionDelayTicks": 2, "servers": {"example:25565": {"seed": "123", "nextRoll": -1}}}""";
		LibrarianRerollConfig config = LibrarianRerollConfig.parse(new java.io.StringReader(old));
		check(helper, config != null && config.targets.size() == 1, "targets: " + (config == null ? null : config.targets.size()));
		LibrarianRerollConfig.TargetEntry target = config.targets.getFirst();
		check(helper, target.enchantment.equals("minecraft:protection") && target.minLevel == 4 && target.maxPrice == 64, "migrated target is wrong");
		check(helper, config.editor.enchantment.equals("minecraft:protection") && config.editor.minLevel == 4, "add row not seeded");
		check(helper, config.targetEnchantment == null, "old field left behind");
		check(helper, config.servers.get("example:25565").seed.equals("123"), "server seed lost");

		LibrarianRerollConfig fresh = LibrarianRerollConfig.parse(new java.io.StringReader("{\"targets\": [], \"actionDelayTicks\": 2}"));
		check(helper, fresh != null && fresh.targets.isEmpty(), "an emptied list came back non-empty");
		helper.succeed();
	}

	/** Locating a run of observations gives back the position they came from. */
	@GameTest
	public void locatesObservedRun(GameTestHelper helper) {
		TradeTable table = TradeTable.fromRegistries(helper.getLevel().registryAccess()).orElseThrow();
		TradeRng start = TradeRng.forSequence(8848607748424184544L, LibrarianSequence.SEQUENCE_ID);
		List<LibrarianRoll> rolls = LibrarianSequence.upcoming(start, 0, table, 20_000);
		int at = 12_345;
		long[] chain = {rolls.get(at).encode(), rolls.get(at + 1).encode(), rolls.get(at + 2).encode(), rolls.get(at + 3).encode()};
		List<LibrarianSequence.Candidate> found = LibrarianSequence.locate(start, 0, table, chain, 1_000_000, 2);
		check(helper, found.size() == 1 && found.getFirst().startIndex() == at, "located " + found.size() + " candidates");
		helper.succeed();
	}

	/**
	 * The multiplayer path through the tracker: find the position from observed rolls, follow along,
	 * recover after rolls it didn't see (other villagers, other players), and resume from a saved position.
	 */
	@GameTest
	public void trackerSyncsFromObservations(GameTestHelper helper) {
		TradeTable table = TradeTable.fromRegistries(helper.getLevel().registryAccess()).orElseThrow();
		long seed = 8848607748424184544L;
		List<LibrarianRoll> rolls = LibrarianSequence.upcoming(TradeRng.forSequence(seed, LibrarianSequence.SEQUENCE_ID), 0, table, 5_000);
		SequenceTracker tracker = new SequenceTracker(Runnable::run, Runnable::run);
		tracker.setTable(table);
		tracker.setSeed(seed, -1);
		check(helper, tracker.mode() == SequenceTracker.Mode.UNSYNCED, "a new seed should start unsynced");

		int next = 1_700;
		int start = next;
		while (tracker.mode() != SequenceTracker.Mode.SYNCED && next < start + 10) {
			tracker.observe(rolls.get(next++));
		}
		check(helper, tracker.mode() == SequenceTracker.Mode.SYNCED && tracker.cursorIndex() == next,
				"after " + (next - start) + " observations: " + tracker.mode() + " at " + tracker.cursorIndex() + ", expected " + next);
		check(helper, tracker.observe(rolls.get(next++)) == SequenceTracker.Observation.MATCHED, "didn't follow the next roll");

		next += 7;
		check(helper, tracker.observe(rolls.get(next++)) == SequenceTracker.Observation.MISMATCH, "missed rolls went unnoticed");
		start = next;
		while (tracker.mode() != SequenceTracker.Mode.SYNCED && next < start + 10) {
			tracker.observe(rolls.get(next++));
		}
		check(helper, tracker.mode() == SequenceTracker.Mode.SYNCED && tracker.cursorIndex() == next,
				"after skipped rolls: " + tracker.mode() + " at " + tracker.cursorIndex() + ", expected " + next);

		tracker.setSeed(seed, next);
		check(helper, tracker.mode() == SequenceTracker.Mode.UNVERIFIED, "resumed position should wait for confirmation");
		check(helper, tracker.observe(rolls.get(next)) == SequenceTracker.Observation.MATCHED
				&& tracker.mode() == SequenceTracker.Mode.SYNCED, "resumed position didn't confirm");
		helper.succeed();
	}

	private static void checkRolls(GameTestHelper helper, TradeTable table, List<LibrarianRoll> predicted) {
		var librarian = BuiltInRegistries.VILLAGER_PROFESSION.getOrThrow(VillagerProfession.LIBRARIAN);
		for (int i = 0; i < predicted.size(); i++) {
			Villager villager = helper.spawn(EntityTypes.VILLAGER, new BlockPos(1, 1, 1));
			villager.setVillagerData(villager.getVillagerData().withProfession(librarian).withLevel(1));
			LibrarianRoll actual = OfferReader.read(villager.getOffers(), table);
			villager.discard();
			LibrarianRoll expected = predicted.get(i);
			check(helper, actual != null && actual.encode() == expected.encode(),
					"roll " + i + ": predicted " + expected + " but got " + actual);
		}
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			helper.fail(message);
		}
	}
}
