package dev.benzobrist.librarianreroll.predict;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import org.jspecify.annotations.Nullable;

/** Turns a real trade list back into a {@link LibrarianRoll}, so it can be compared with predictions. */
public final class OfferReader {
	private OfferReader() {
	}

	/** The roll behind a novice Librarian's two offers, or null if these aren't exactly that. */
	public static @Nullable LibrarianRoll read(List<MerchantOffer> offers, TradeTable table) {
		if (offers.size() != 2) {
			return null;
		}
		LibrarianOffer first = read(offers.get(0), table);
		LibrarianOffer second = read(offers.get(1), table);
		return first == null || second == null ? null : new LibrarianRoll(-1, first, second);
	}

	public static @Nullable LibrarianOffer read(MerchantOffer offer, TradeTable table) {
		ItemStack result = offer.getResult();
		// The base cost is what the trade was rolled with; getCostA() adds demand and discounts.
		ItemStack cost = offer.getBaseCostA();
		if (result.is(Items.ENCHANTED_BOOK) && cost.is(Items.EMERALD)) {
			ItemEnchantments stored = result.get(DataComponents.STORED_ENCHANTMENTS);
			if (stored == null || stored.size() != 1) {
				return null;
			}
			Object2IntMap.Entry<Holder<Enchantment>> enchantment = stored.entrySet().iterator().next();
			Optional<Identifier> id = enchantment.getKey().unwrapKey().map(key -> key.identifier());
			Optional<TradeTable.Entry> entry = id.flatMap(table::byId);
			return entry.map(e -> LibrarianOffer.book(e, enchantment.getIntValue(), cost.getCount())).orElse(null);
		}
		if (result.is(Items.BOOKSHELF) && cost.is(Items.EMERALD)) {
			return LibrarianOffer.bookshelf();
		}
		if (result.is(Items.EMERALD) && cost.is(Items.PAPER)) {
			return LibrarianOffer.paper();
		}
		return null;
	}
}
