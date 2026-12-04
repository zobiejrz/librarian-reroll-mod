package dev.benzobrist.librarianreroll.predict;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;

/**
 * Vanilla novice Librarian trade generation (26.1 and later, Trade Rebalance off), replayed draw for draw.
 *
 * <p>The trade set {@code minecraft:librarian/level_1} draws its offers from the world-wide random
 * sequence {@code minecraft:trade_set/librarian/level_1}, so every villager that becomes a Librarian
 * anywhere in the world takes the next roll. A roll picks 2 of [paper, book, bookshelf] without
 * replacement. A book draws an enchantment from {@code #tradeable}, a level if it has more than one, and
 * a price of {@code 2 + nextInt(5 + 10 * level) + 3 * level}, doubled for {@code #double_trade_price},
 * capped at 64.
 */
public final class LibrarianSequence {
	public static final Identifier SEQUENCE_ID = Identifier.withDefaultNamespace("trade_set/librarian/level_1");
	public static final int PAPER_COUNT = 24;
	public static final int BOOKSHELF_PRICE = 9;
	private static final int EMERALD_STACK = 64;
	private static final int PAPER = LibrarianOffer.Kind.PAPER.ordinal();
	private static final int BOOKSHELF = LibrarianOffer.Kind.BOOKSHELF.ordinal();
	private static final int BOOK = LibrarianOffer.Kind.BOOK.ordinal();
	/** The order of {@code #minecraft:librarian/level_1}. */
	private static final int[] TRADES = {PAPER, BOOK, BOOKSHELF};

	private LibrarianSequence() {
	}

	public record Hit(long offset, long roll) {
	}

	/** Where a run of consecutive observed rolls could sit: its first index, and the state after its last roll. */
	public record Candidate(long startIndex, TradeRng after) {
	}

	public static long pack(int first, int second) {
		return (long) first << 32 | second & 0xFFFFFFFFL;
	}

	public static int firstOf(long packed) {
		return (int) (packed >>> 32);
	}

	public static int secondOf(long packed) {
		return (int) packed;
	}

	/** Rolls the next pair of offers, advancing {@code rng} exactly as far as vanilla would. */
	public static long next(TradeRng rng, TradeTable table) {
		int pick = rng.nextInt(TRADES.length);
		// The first offer is generated before the second pick, so its draws come in between.
		int first = offer(TRADES[pick], rng, table);
		int restA = TRADES[pick == 0 ? 1 : 0];
		int restB = TRADES[pick == 2 ? 1 : 2];
		int second = offer(rng.nextInt(2) == 0 ? restA : restB, rng, table);
		return pack(first, second);
	}

	private static int offer(int kind, TradeRng rng, TradeTable table) {
		if (kind == PAPER) {
			return LibrarianOffer.encodePaper();
		}
		if (kind == BOOKSHELF) {
			return LibrarianOffer.encodeBookshelf();
		}
		int index = rng.nextInt(table.size());
		TradeTable.Entry entry = table.get(index);
		// Mth.nextInt(random, min, max) draws nothing when min >= max, e.g. Mending.
		int level = entry.minLevel() >= entry.maxLevel() ? entry.minLevel()
				: rng.nextInt(entry.maxLevel() - entry.minLevel() + 1) + entry.minLevel();
		int price = 2 + rng.nextInt(5 + level * 10) + 3 * level;
		if (entry.doublePrice()) {
			price *= 2;
		}
		return LibrarianOffer.encodeBook(index, level, Math.min(price, EMERALD_STACK));
	}

	public static List<LibrarianRoll> upcoming(TradeRng start, long startIndex, TradeTable table, int count) {
		TradeRng rng = start.copy();
		List<LibrarianRoll> rolls = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			rolls.add(LibrarianRoll.decode(startIndex < 0 ? -1 : startIndex + i, next(rng, table), table));
		}
		return rolls;
	}

	/** The first roll within {@code limit} with an offer matching {@code target}, or null. Offset 0 is the next roll. */
	public static Hit findNext(TradeRng start, TradeTable table, Target target, long limit) {
		int enchantmentIndex = table.byId(target.enchantment()).map(TradeTable.Entry::index).orElse(-1);
		if (enchantmentIndex < 0) {
			return null;
		}
		TradeRng rng = start.copy();
		for (long offset = 0; offset < limit; offset++) {
			long roll = next(rng, table);
			if (target.matches(firstOf(roll), enchantmentIndex) || target.matches(secondOf(roll), enchantmentIndex)) {
				return new Hit(offset, roll);
			}
		}
		return null;
	}

	/**
	 * The first roll within {@code limit} for each target, in one pass: {@code hits[i]} is for
	 * {@code targets.get(i)}, or null if it doesn't come up.
	 */
	public static Hit[] findNextEach(TradeRng start, TradeTable table, List<Target> targets, long limit) {
		Hit[] hits = new Hit[targets.size()];
		int[] indexes = new int[targets.size()];
		int remaining = 0;
		for (int i = 0; i < indexes.length; i++) {
			indexes[i] = table.byId(targets.get(i).enchantment()).map(TradeTable.Entry::index).orElse(-1);
			if (indexes[i] >= 0) {
				remaining++;
			}
		}
		TradeRng rng = start.copy();
		for (long offset = 0; offset < limit && remaining > 0; offset++) {
			long roll = next(rng, table);
			int first = firstOf(roll);
			int second = secondOf(roll);
			for (int i = 0; i < indexes.length; i++) {
				if (hits[i] == null && indexes[i] >= 0
						&& (targets.get(i).matches(first, indexes[i]) || targets.get(i).matches(second, indexes[i]))) {
					hits[i] = new Hit(offset, roll);
					remaining--;
				}
			}
		}
		return hits;
	}

	/**
	 * Each roll within {@code limit} that offers the target book (at least its level, any price) cheaper
	 * than every roll before it: the price you could get by rerolling that far.
	 */
	public static List<Hit> cheaperOffers(TradeRng start, TradeTable table, Target target, long limit, int maxHits) {
		List<Hit> hits = new ArrayList<>();
		int enchantmentIndex = table.byId(target.enchantment()).map(TradeTable.Entry::index).orElse(-1);
		if (enchantmentIndex < 0) {
			return hits;
		}
		Target anyPrice = new Target(target.enchantment(), target.minLevel(), Target.MAX_PRICE);
		int best = Integer.MAX_VALUE;
		TradeRng rng = start.copy();
		for (long offset = 0; offset < limit && hits.size() < maxHits; offset++) {
			long roll = next(rng, table);
			for (int packed : new int[]{firstOf(roll), secondOf(roll)}) {
				if (anyPrice.matches(packed, enchantmentIndex) && LibrarianOffer.priceOf(packed) < best) {
					best = LibrarianOffer.priceOf(packed);
					hits.add(new Hit(offset, roll));
				}
			}
		}
		return hits;
	}

	/** How many rolls take {@code start} to {@code target}, or -1 if not within {@code limit}. */
	public static long distance(TradeRng start, TradeRng target, TradeTable table, long limit) {
		TradeRng rng = start.copy();
		for (long rolls = 0; rolls <= limit; rolls++) {
			if (rng.sameState(target)) {
				return rolls;
			}
			next(rng, table);
		}
		return -1;
	}

	/**
	 * Every place within {@code limit} rolls of {@code start} where {@code chain} (packed consecutive rolls)
	 * appears, stopping at {@code maxCandidates}.
	 */
	public static List<Candidate> locate(TradeRng start, long startIndex, TradeTable table, long[] chain, long limit, int maxCandidates) {
		List<Candidate> candidates = new ArrayList<>();
		int length = chain.length;
		if (length == 0) {
			return candidates;
		}
		TradeRng rng = start.copy();
		// Starts of partial matches still alive; each has matched chain[0 .. position - start).
		long[] starts = new long[length];
		int alive = 0;
		for (long position = startIndex; position < startIndex + limit; position++) {
			long roll = next(rng, table);
			int kept = 0;
			for (int i = 0; i < alive; i++) {
				long partial = starts[i];
				int matched = (int) (position - partial);
				if (chain[matched] != roll) {
					continue;
				}
				if (matched == length - 1) {
					candidates.add(new Candidate(partial, rng.copy()));
					if (candidates.size() >= maxCandidates) {
						return candidates;
					}
				} else {
					starts[kept++] = partial;
				}
			}
			alive = kept;
			if (chain[0] == roll) {
				if (length == 1) {
					candidates.add(new Candidate(position, rng.copy()));
					if (candidates.size() >= maxCandidates) {
						return candidates;
					}
				} else {
					starts[alive++] = position;
				}
			}
		}
		return candidates;
	}
}
