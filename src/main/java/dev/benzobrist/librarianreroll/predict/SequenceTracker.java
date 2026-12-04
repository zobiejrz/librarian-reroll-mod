package dev.benzobrist.librarianreroll.predict;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.jspecify.annotations.Nullable;

/**
 * Where the world is in its Librarian sequence. In singleplayer it is read live from the integrated
 * server ({@link Mode#LIVE}). On a server the client only knows the seed, so it finds its place by
 * matching consecutive observed rolls against the seed's sequence, like villageroll.com's "Find my
 * spot", then follows along one roll per observation. All methods run on the client thread; searches
 * run on {@code background} and report back on {@code mainThread}.
 */
public final class SequenceTracker {
	public enum Mode {
		/** No seed and no singleplayer world: nothing to predict from. */
		NO_SEED,
		/** Read from the integrated server: always exact. */
		LIVE,
		/** Located by observations and confirmed since. */
		SYNCED,
		/** Resumed from a saved position; the next observation confirms it. */
		UNVERIFIED,
		/** A seed but no position yet. */
		UNSYNCED
	}

	public enum Observation {
		IGNORED,
		/** Matched the prediction; the tracker moved on one roll. */
		MATCHED,
		/** Didn't match: someone else rolled, or the seed is wrong. The tracker went back to searching. */
		MISMATCH,
		/** Added to the observations being searched for. */
		SEARCHING
	}

	/** Rolls searched from roll 0 when the tracker has no idea where it is. */
	public static final long FULL_SEARCH = 2_000_000L;
	/** Rolls searched past the last known position after a mismatch, before trying from 0. */
	private static final long RESYNC_WINDOW = 50_000L;
	private static final long LIVE_INDEX_LIMIT = 5_000_000L;
	private static final int MAX_CHAIN = 8;

	private final Executor background;
	private final Executor mainThread;
	private @Nullable TradeTable table;
	private Mode mode = Mode.NO_SEED;
	private long seed;
	/** The state the next roll comes from, when known. */
	private @Nullable TradeRng cursor;
	/** The index of the next roll, or -1 if not known (a live state too far from roll 0 to count). */
	private long cursorIndex = -1;
	/** Consecutive observations not yet located, oldest first. */
	private final List<Long> chain = new ArrayList<>();
	/** Where the last known position was, to look there first after a mismatch. */
	private long hintIndex = -1;
	private int lastCandidates = -1;
	private boolean searching;
	/** Bumped whenever the inputs change, so a stale search result is dropped. */
	private int generation;
	private @Nullable TradeRng liveFresh;

	public SequenceTracker(Executor background, Executor mainThread) {
		this.background = background;
		this.mainThread = mainThread;
	}

	public void reset() {
		this.generation++;
		this.table = null;
		this.mode = Mode.NO_SEED;
		this.cursor = null;
		this.cursorIndex = -1;
		this.chain.clear();
		this.hintIndex = -1;
		this.lastCandidates = -1;
		this.searching = false;
		this.liveFresh = null;
	}

	public void setTable(@Nullable TradeTable table) {
		this.table = table;
	}

	public @Nullable TradeTable table() {
		return this.table;
	}

	/** A seed typed in for a server. {@code resumeIndex} is a saved position, or -1. */
	public void setSeed(long seed, long resumeIndex) {
		this.generation++;
		this.seed = seed;
		this.chain.clear();
		this.searching = false;
		this.lastCandidates = -1;
		this.hintIndex = -1;
		this.cursor = null;
		this.cursorIndex = -1;
		this.mode = Mode.UNSYNCED;
		if (resumeIndex >= 0 && this.table != null && resumeIndex <= FULL_SEARCH) {
			TradeRng rng = TradeRng.forSequence(seed, LibrarianSequence.SEQUENCE_ID);
			for (long i = 0; i < resumeIndex; i++) {
				LibrarianSequence.next(rng, this.table);
			}
			this.cursor = rng;
			this.cursorIndex = resumeIndex;
			this.mode = Mode.UNVERIFIED;
		}
	}

	public void clearSeed() {
		this.generation++;
		this.mode = Mode.NO_SEED;
		this.cursor = null;
		this.cursorIndex = -1;
		this.chain.clear();
		this.searching = false;
	}

	/** The integrated server's current state. Counting the rolls since roll 0 happens in the background. */
	public void setLive(LiveSequence.Snapshot snapshot) {
		TradeRng previous = this.mode == Mode.LIVE ? this.cursor : null;
		long previousIndex = this.cursorIndex;
		this.seed = snapshot.worldSeed();
		this.mode = Mode.LIVE;
		this.cursor = snapshot.current().copy();
		this.liveFresh = snapshot.fresh();
		this.chain.clear();
		if (previous != null && previous.sameState(snapshot.current())) {
			return;
		}
		this.generation++;
		int generation = this.generation;
		TradeTable table = this.table;
		if (table == null) {
			this.cursorIndex = -1;
			return;
		}
		TradeRng current = snapshot.current().copy();
		TradeRng fresh = snapshot.fresh().copy();
		this.searching = true;
		CompletableFuture.supplyAsync(() -> {
			if (previous != null && previousIndex >= 0) {
				long step = LibrarianSequence.distance(previous, current, table, 1_000);
				if (step >= 0) {
					return previousIndex + step;
				}
			}
			return LibrarianSequence.distance(fresh, current, table, LIVE_INDEX_LIMIT);
		}, this.background).thenAcceptAsync(index -> {
			if (generation == this.generation) {
				this.cursorIndex = index;
				this.searching = false;
			}
		}, this.mainThread);
	}

	/** A freshly rolled Librarian's offers, seen in its trade menu. */
	public Observation observe(LibrarianRoll roll) {
		if (this.table == null) {
			return Observation.IGNORED;
		}
		long packed = roll.encode();
		switch (this.mode) {
			case NO_SEED, LIVE -> {
				// Live mode re-reads the server instead.
				return Observation.IGNORED;
			}
			case SYNCED, UNVERIFIED -> {
				TradeRng next = this.cursor.copy();
				if (LibrarianSequence.next(next, this.table) == packed) {
					this.cursor = next;
					this.cursorIndex++;
					this.mode = Mode.SYNCED;
					return Observation.MATCHED;
				}
				this.hintIndex = this.cursorIndex;
				this.mode = Mode.UNSYNCED;
				this.cursor = null;
				this.cursorIndex = -1;
				this.chain.clear();
				this.chain.add(packed);
				startSearch();
				return Observation.MISMATCH;
			}
			default -> {
				this.chain.add(packed);
				if (this.chain.size() > MAX_CHAIN) {
					this.chain.removeFirst();
				}
				startSearch();
				return Observation.SEARCHING;
			}
		}
	}

	private record SearchResult(List<LibrarianSequence.Candidate> candidates, int chainLength) {
	}

	private void startSearch() {
		TradeTable table = this.table;
		if (table == null) {
			return;
		}
		this.generation++;
		int generation = this.generation;
		long[] chainArray = this.chain.stream().mapToLong(Long::longValue).toArray();
		long seed = this.seed;
		long hint = this.hintIndex;
		this.searching = true;
		CompletableFuture.supplyAsync(() -> {
			TradeRng start = TradeRng.forSequence(seed, LibrarianSequence.SEQUENCE_ID);
			if (hint >= 0) {
				TradeRng atHint = start.copy();
				for (long i = 0; i < hint; i++) {
					LibrarianSequence.next(atHint, table);
				}
				List<LibrarianSequence.Candidate> near = LibrarianSequence.locate(atHint, hint, table, chainArray, RESYNC_WINDOW, 2);
				if (near.size() == 1) {
					return new SearchResult(near, chainArray.length);
				}
			}
			return new SearchResult(LibrarianSequence.locate(start, 0, table, chainArray, FULL_SEARCH, 2), chainArray.length);
		}, this.background).thenAcceptAsync(result -> applySearch(generation, result), this.mainThread);
	}

	private void applySearch(int generation, SearchResult result) {
		if (generation != this.generation) {
			return;
		}
		this.searching = false;
		this.lastCandidates = result.candidates().size();
		if (result.candidates().size() == 1) {
			LibrarianSequence.Candidate candidate = result.candidates().getFirst();
			this.cursor = candidate.after();
			this.cursorIndex = candidate.startIndex() + result.chainLength();
			this.mode = Mode.SYNCED;
			this.chain.clear();
			this.hintIndex = -1;
		} else if (result.candidates().isEmpty() && this.chain.size() > 1) {
			// An unseen roll (another villager, another player) broke the run: start again from the latest.
			long latest = this.chain.getLast();
			this.chain.clear();
			this.chain.add(latest);
			startSearch();
		}
	}

	public Mode mode() {
		return this.mode;
	}

	public long seed() {
		return this.seed;
	}

	public boolean hasPosition() {
		return this.cursor != null && this.table != null;
	}

	public @Nullable TradeRng cursor() {
		return this.cursor == null ? null : this.cursor.copy();
	}

	public long cursorIndex() {
		return this.cursorIndex;
	}

	public int observationCount() {
		return this.chain.size();
	}

	/** Positions the last search found: 0 none, 1 located, 2 or more still ambiguous, -1 no search yet. */
	public int lastCandidates() {
		return this.lastCandidates;
	}

	public boolean isSearching() {
		return this.searching;
	}

	/** The state roll 0 of this seed rolls from: a brand-new world, shown as a preview while unsynced. */
	public @Nullable TradeRng freshStart() {
		if (this.mode == Mode.NO_SEED) {
			return null;
		}
		if (this.mode == Mode.LIVE && this.liveFresh != null) {
			return this.liveFresh.copy();
		}
		return TradeRng.forSequence(this.seed, LibrarianSequence.SEQUENCE_ID);
	}
}
