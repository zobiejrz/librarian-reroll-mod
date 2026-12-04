package dev.benzobrist.librarianreroll.client;

import dev.benzobrist.librarianreroll.predict.Target;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The books the bot is looking for, saved in the config. The bot reads it on every reroll, so it can be
 * changed from the menu while a run is going.
 */
public final class TargetList {
	private static @Nullable List<Target> cache;

	private TargetList() {
	}

	public static List<Target> get() {
		if (cache == null) {
			List<Target> targets = new ArrayList<>();
			for (LibrarianRerollConfig.TargetEntry entry : LibrarianRerollConfig.get().targets) {
				Identifier id = entry.enchantment == null ? null : Identifier.tryParse(entry.enchantment);
				if (id != null) {
					targets.add(new Target(id, Math.max(1, entry.minLevel), Math.clamp(entry.maxPrice, 1, Target.MAX_PRICE)));
				}
			}
			cache = List.copyOf(targets);
		}
		return cache;
	}

	/** Adds a target, or changes the price of the one already there for that book and level. */
	public static void add(Target target) {
		List<Target> targets = new ArrayList<>(get());
		int existing = -1;
		for (int i = 0; i < targets.size(); i++) {
			Target other = targets.get(i);
			if (other.enchantment().equals(target.enchantment()) && other.minLevel() == target.minLevel()) {
				existing = i;
			}
		}
		if (existing >= 0) {
			targets.set(existing, target);
		} else {
			targets.add(target);
		}
		set(targets);
	}

	public static void remove(int index) {
		List<Target> targets = new ArrayList<>(get());
		if (index >= 0 && index < targets.size()) {
			targets.remove(index);
			set(targets);
		}
	}

	public static void set(List<Target> targets) {
		LibrarianRerollConfig config = LibrarianRerollConfig.get();
		config.targets = new ArrayList<>();
		for (Target target : targets) {
			config.targets.add(new LibrarianRerollConfig.TargetEntry(target.enchantment().toString(), target.minLevel(), target.maxPrice()));
		}
		config.save();
		cache = null;
	}
}
