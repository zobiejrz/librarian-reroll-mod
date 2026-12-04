package dev.benzobrist.librarianreroll.predict;

import org.jspecify.annotations.Nullable;

/**
 * One novice Librarian offer. Scans work on the packed int form ({@link #encode}) so that walking
 * millions of rolls allocates nothing; the record is for display and for reading real trade menus.
 *
 * @param price the base emerald price, before demand and reputation discounts
 */
public record LibrarianOffer(Kind kind, TradeTable.@Nullable Entry enchantment, int level, int price) {
	public enum Kind {
		PAPER,
		BOOKSHELF,
		BOOK
	}

	private static final int KIND_BITS = 2;
	private static final int INDEX_BITS = 8;
	private static final int LEVEL_BITS = 4;

	public static LibrarianOffer paper() {
		return new LibrarianOffer(Kind.PAPER, null, 0, LibrarianSequence.PAPER_COUNT);
	}

	public static LibrarianOffer bookshelf() {
		return new LibrarianOffer(Kind.BOOKSHELF, null, 0, LibrarianSequence.BOOKSHELF_PRICE);
	}

	public static LibrarianOffer book(TradeTable.Entry enchantment, int level, int price) {
		return new LibrarianOffer(Kind.BOOK, enchantment, level, price);
	}

	public boolean isBook() {
		return this.kind == Kind.BOOK;
	}

	public int encode() {
		if (this.kind != Kind.BOOK || this.enchantment == null) {
			return this.kind.ordinal();
		}
		return encodeBook(this.enchantment.index(), this.level, this.price);
	}

	static int encodeBook(int enchantmentIndex, int level, int price) {
		return Kind.BOOK.ordinal()
				| enchantmentIndex << KIND_BITS
				| level << KIND_BITS + INDEX_BITS
				| price << KIND_BITS + INDEX_BITS + LEVEL_BITS;
	}

	static int encodePaper() {
		return Kind.PAPER.ordinal();
	}

	static int encodeBookshelf() {
		return Kind.BOOKSHELF.ordinal();
	}

	public static Kind kindOf(int packed) {
		return Kind.values()[packed & (1 << KIND_BITS) - 1];
	}

	public static int enchantmentIndexOf(int packed) {
		return packed >>> KIND_BITS & (1 << INDEX_BITS) - 1;
	}

	public static int levelOf(int packed) {
		return packed >>> KIND_BITS + INDEX_BITS & (1 << LEVEL_BITS) - 1;
	}

	public static int priceOf(int packed) {
		return packed >>> KIND_BITS + INDEX_BITS + LEVEL_BITS;
	}

	public static LibrarianOffer decode(int packed, TradeTable table) {
		return switch (kindOf(packed)) {
			case PAPER -> paper();
			case BOOKSHELF -> bookshelf();
			case BOOK -> book(table.get(enchantmentIndexOf(packed)), levelOf(packed), priceOf(packed));
		};
	}
}
