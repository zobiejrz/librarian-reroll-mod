package dev.benzobrist.librarianreroll.predict;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * The enchantments a novice Librarian can put on a book, in the order of {@code #minecraft:tradeable}.
 * The order matters: the book trade picks {@code options[nextInt(size)]}. Clients receive the server's
 * resolved tags in the same order, so a table built from the client's registries matches the server.
 */
public final class TradeTable {
	public record Entry(int index, Holder<Enchantment> holder, Identifier id, int minLevel, int maxLevel, boolean doublePrice) {
	}

	private final List<Entry> entries;
	private final Map<Identifier, Entry> byId = new HashMap<>();

	private TradeTable(List<Entry> entries) {
		this.entries = List.copyOf(entries);
		for (Entry entry : this.entries) {
			this.byId.put(entry.id(), entry);
		}
	}

	public static Optional<TradeTable> fromRegistries(HolderLookup.Provider registries) {
		Optional<? extends HolderLookup.RegistryLookup<Enchantment>> lookup = registries.lookup(Registries.ENCHANTMENT);
		if (lookup.isEmpty()) {
			return Optional.empty();
		}
		Optional<HolderSet.Named<Enchantment>> tradeable = lookup.get().get(EnchantmentTags.TRADEABLE);
		if (tradeable.isEmpty() || tradeable.get().size() == 0) {
			return Optional.empty();
		}
		Optional<HolderSet.Named<Enchantment>> doublePrice = lookup.get().get(EnchantmentTags.DOUBLE_TRADE_PRICE);
		List<Entry> entries = new ArrayList<>();
		for (Holder<Enchantment> holder : tradeable.get()) {
			Optional<Identifier> id = holder.unwrapKey().map(key -> key.identifier());
			if (id.isEmpty()) {
				return Optional.empty();
			}
			Enchantment enchantment = holder.value();
			boolean doubled = doublePrice.isPresent() && doublePrice.get().contains(holder);
			entries.add(new Entry(entries.size(), holder, id.get(), enchantment.getMinLevel(), enchantment.getMaxLevel(), doubled));
		}
		return Optional.of(new TradeTable(entries));
	}

	public int size() {
		return this.entries.size();
	}

	public Entry get(int index) {
		return this.entries.get(index);
	}

	public List<Entry> entries() {
		return this.entries;
	}

	public Optional<Entry> byId(Identifier id) {
		return Optional.ofNullable(this.byId.get(id));
	}
}
