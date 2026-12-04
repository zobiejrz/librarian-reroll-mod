package dev.benzobrist.librarianreroll.client;

import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LibrarianSequence;
import dev.benzobrist.librarianreroll.predict.SequenceTracker;
import dev.benzobrist.librarianreroll.predict.Target;
import dev.benzobrist.librarianreroll.predict.TradeRng;
import dev.benzobrist.librarianreroll.predict.TradeTable;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Lookahead from the tracker's current position, cached until the position or the target changes,
 * since the menu and HUD ask every frame and a scan can cover hundreds of thousands of rolls.
 */
public final class Forecast {
	/** How far ahead the menu and HUD look for the target. */
	public static final long LOOKAHEAD = 500_000L;
	private static final int CHEAPER_HITS = 8;

	/** {@code query} is what was asked: a target, a target list, or null for plain upcoming rolls. */
	private record Key(long seedLo, long seedHi, long index, @Nullable Object query, TradeTable table) {
	}

	private static @Nullable Key nextKey;
	private static LibrarianSequence.@Nullable Hit next;
	private static @Nullable Key cheaperKey;
	private static List<LibrarianSequence.Hit> cheaper = List.of();
	private static @Nullable Key eachKey;
	private static LibrarianSequence.Hit[] each = new LibrarianSequence.Hit[0];
	private static @Nullable Key upcomingKey;
	private static List<LibrarianRoll> upcoming = List.of();

	private Forecast() {
	}

	/** Where predictions start from: the real position, or roll 0 as a preview when there is none. */
	public record Start(TradeRng rng, long index, boolean preview, TradeTable table) {
	}

	public static @Nullable Start start() {
		SequenceTracker tracker = PredictorState.tracker();
		TradeTable table = tracker.table();
		if (table == null) {
			return null;
		}
		TradeRng cursor = tracker.cursor();
		if (cursor != null) {
			return new Start(cursor, tracker.cursorIndex(), false, table);
		}
		TradeRng fresh = tracker.freshStart();
		return fresh == null ? null : new Start(fresh, 0, true, table);
	}

	private static @Nullable Key key(@Nullable Start start, @Nullable Object query) {
		return start == null ? null : new Key(start.rng().seedLo(), start.rng().seedHi(), start.index(), query, start.table());
	}

	/** The next roll for each target in the list, within {@link #LOOKAHEAD}, or null where it doesn't come up. */
	public static LibrarianSequence.Hit[] nextEach(@Nullable Start start, List<Target> targets) {
		Key key = key(start, targets);
		if (key == null) {
			return new LibrarianSequence.Hit[targets.size()];
		}
		if (!key.equals(eachKey)) {
			eachKey = key;
			each = LibrarianSequence.findNextEach(start.rng(), start.table(), targets, LOOKAHEAD);
		}
		return each;
	}

	/** Which target in the list comes up first, or -1 if none do within {@link #LOOKAHEAD}. */
	public static int soonest(LibrarianSequence.Hit[] hits) {
		int soonest = -1;
		for (int i = 0; i < hits.length; i++) {
			if (hits[i] != null && (soonest < 0 || hits[i].offset() < hits[soonest].offset())) {
				soonest = i;
			}
		}
		return soonest;
	}

	/** The next roll offering the target, within {@link #LOOKAHEAD}; offset 0 is the very next roll. */
	public static LibrarianSequence.@Nullable Hit next(@Nullable Start start, Target target) {
		Key key = key(start, target);
		if (key == null) {
			return null;
		}
		if (!key.equals(nextKey)) {
			nextKey = key;
			next = LibrarianSequence.findNext(start.rng(), start.table(), target, LOOKAHEAD);
		}
		return next;
	}

	/** Successively cheaper rolls offering the target book at any price. */
	public static List<LibrarianSequence.Hit> cheaper(@Nullable Start start, Target target) {
		Key key = key(start, target);
		if (key == null) {
			return List.of();
		}
		if (!key.equals(cheaperKey)) {
			cheaperKey = key;
			cheaper = LibrarianSequence.cheaperOffers(start.rng(), start.table(), target, LOOKAHEAD, CHEAPER_HITS);
		}
		return cheaper;
	}

	public static List<LibrarianRoll> upcoming(@Nullable Start start, int count) {
		Key key = key(start, null);
		if (key == null) {
			return List.of();
		}
		if (!key.equals(upcomingKey) || upcoming.size() < count) {
			upcomingKey = key;
			upcoming = LibrarianSequence.upcoming(start.rng(), start.index(), start.table(), count);
		}
		return upcoming.subList(0, count);
	}
}
