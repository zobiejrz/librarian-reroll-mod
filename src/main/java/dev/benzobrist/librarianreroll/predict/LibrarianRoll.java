package dev.benzobrist.librarianreroll.predict;

/**
 * The two offers a villager gets when it becomes a Librarian, in menu order.
 *
 * @param index the position in the world's Librarian sequence (0 is the first Librarian ever), or -1 if unknown
 */
public record LibrarianRoll(long index, LibrarianOffer first, LibrarianOffer second) {
	public static LibrarianRoll decode(long index, long packed, TradeTable table) {
		return new LibrarianRoll(index, LibrarianOffer.decode(LibrarianSequence.firstOf(packed), table),
				LibrarianOffer.decode(LibrarianSequence.secondOf(packed), table));
	}

	public long encode() {
		return LibrarianSequence.pack(this.first.encode(), this.second.encode());
	}

	public boolean matches(Target target) {
		return target.matches(this.first) || target.matches(this.second);
	}

	/** The offer that satisfies {@code target}, or null. */
	public LibrarianOffer matching(Target target) {
		if (target.matches(this.first)) {
			return this.first;
		}
		return target.matches(this.second) ? this.second : null;
	}
}
