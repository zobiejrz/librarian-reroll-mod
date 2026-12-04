package dev.benzobrist.librarianreroll.predict;

import net.minecraft.resources.Identifier;

/**
 * What the reroller stops on: a book with this enchantment, at least {@code minLevel}, costing at most
 * {@code maxPrice} base emeralds (the price before demand and reputation discounts).
 */
public record Target(Identifier enchantment, int minLevel, int maxPrice) {
	public static final int MAX_PRICE = 64;

	public boolean matches(LibrarianOffer offer) {
		return offer.isBook() && offer.enchantment() != null && offer.enchantment().id().equals(this.enchantment)
				&& offer.level() >= this.minLevel && offer.price() <= this.maxPrice;
	}

	/** The same test on a packed offer, given the target's index in the trade table. */
	boolean matches(int packed, int enchantmentIndex) {
		return LibrarianOffer.kindOf(packed) == LibrarianOffer.Kind.BOOK
				&& LibrarianOffer.enchantmentIndexOf(packed) == enchantmentIndex
				&& LibrarianOffer.levelOf(packed) >= this.minLevel
				&& LibrarianOffer.priceOf(packed) <= this.maxPrice;
	}
}
