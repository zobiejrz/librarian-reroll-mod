package dev.benzobrist.librarianreroll.predict;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.RandomSupport;

/**
 * A copyable Xoroshiro128++ with the same draws as vanilla's {@code XoroshiroRandomSource}. Vanilla's
 * source hides its state, and the predictor needs to copy it on every lookahead, so this mirrors it.
 */
public final class TradeRng {
	private long seedLo;
	private long seedHi;

	public TradeRng(long seedLo, long seedHi) {
		if ((seedLo | seedHi) == 0L) {
			seedLo = RandomSupport.GOLDEN_RATIO_64;
			seedHi = RandomSupport.SILVER_RATIO_64;
		}
		this.seedLo = seedLo;
		this.seedHi = seedHi;
	}

	/**
	 * The fresh state of a named random sequence, as {@code RandomSequences.createSequence} builds it.
	 * The defaults (salt 0, both flags on) apply unless someone ran {@code /random reset} with others.
	 */
	public static TradeRng forSequence(long worldSeed, int salt, boolean includeWorldSeed, boolean includeSequenceId, Identifier key) {
		long seed = (includeWorldSeed ? worldSeed : 0L) ^ salt;
		RandomSupport.Seed128bit seed128 = RandomSupport.upgradeSeedTo128bitUnmixed(seed);
		if (includeSequenceId) {
			seed128 = seed128.xor(RandomSupport.seedFromHashOf(key.toString()));
		}
		seed128 = seed128.mixed();
		return new TradeRng(seed128.seedLo(), seed128.seedHi());
	}

	public static TradeRng forSequence(long worldSeed, Identifier key) {
		return forSequence(worldSeed, 0, true, true, key);
	}

	public TradeRng copy() {
		return new TradeRng(this.seedLo, this.seedHi);
	}

	public long seedLo() {
		return this.seedLo;
	}

	public long seedHi() {
		return this.seedHi;
	}

	public boolean sameState(TradeRng other) {
		return this.seedLo == other.seedLo && this.seedHi == other.seedHi;
	}

	public long nextLong() {
		long s0 = this.seedLo;
		long s1 = this.seedHi;
		long result = Long.rotateLeft(s0 + s1, 17) + s0;
		s1 ^= s0;
		this.seedLo = Long.rotateLeft(s0, 49) ^ s1 ^ s1 << 21;
		this.seedHi = Long.rotateLeft(s1, 28);
		return result;
	}

	public int nextInt() {
		return (int) nextLong();
	}

	/** Lemire's method, exactly as {@code XoroshiroRandomSource.nextInt(int)}. */
	public int nextInt(int bound) {
		if (bound <= 0) {
			throw new IllegalArgumentException("Bound must be positive");
		}
		long randomBits = Integer.toUnsignedLong(nextInt());
		long multiplied = randomBits * bound;
		long fractional = multiplied & 0xFFFFFFFFL;
		if (fractional < bound) {
			int unbiasedStart = Integer.remainderUnsigned(~bound + 1, bound);
			while (fractional < unbiasedStart) {
				randomBits = Integer.toUnsignedLong(nextInt());
				multiplied = randomBits * bound;
				fractional = multiplied & 0xFFFFFFFFL;
			}
		}
		return (int) (multiplied >> 32);
	}
}
