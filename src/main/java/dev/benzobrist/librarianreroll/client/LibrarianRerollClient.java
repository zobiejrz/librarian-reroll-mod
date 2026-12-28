package dev.benzobrist.librarianreroll.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;
import org.jspecify.annotations.Nullable;

public final class LibrarianRerollClient implements ClientModInitializer {
	public static final String MOD_ID = "librarian-reroll";
	private static final String MENU_KEY = "key.librarian-reroll.menu";
	/** With Zobrist Radial installed, its key opens the menu ({@link #openMenu}, named in our fabric.mod.json). */
	private static final boolean HAS_RADIAL = FabricLoader.getInstance().isModLoaded("zobrist-radial");
	private static final String RADIAL_KEY = "key.zobrist-radial.open";
	/** Our own key, or null with Zobrist Radial installed. */
	private static final @Nullable KeyMapping OPEN_MENU = HAS_RADIAL ? null : KeyMappingHelper.registerKeyMapping(new KeyMapping(
			MENU_KEY,
			InputConstants.KEY_J,
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, MOD_ID))
	));

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(LibrarianRerollClient::tick);
		ClientPlayConnectionEvents.JOIN.register((handler, sender, minecraft) -> PredictorState.onJoin(minecraft));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, minecraft) -> {
			RerollBot.reset();
			PredictorState.onDisconnect();
		});
		// Note which villager a trade menu belongs to, so its offers can be tied to the roll seen happening.
		UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (level.isClientSide() && entity instanceof Villager) {
				PredictorState.noteInteraction(entity.getId());
			}
			return InteractionResult.PASS;
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "reroll"), RerollHud::extract);
	}

	/** Opens the menu if no other screen is open. Called by our own key and by Zobrist Radial. */
	public static void openMenu() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.gui.screen() == null) {
			minecraft.gui.setScreen(new LibrarianRerollScreen());
		}
	}

	/** The key that opens the menu right now, for texts that name it. */
	public static Component menuKey() {
		return Component.keybind(HAS_RADIAL ? RADIAL_KEY : MENU_KEY);
	}

	private static void tick(Minecraft minecraft) {
		while (OPEN_MENU != null && OPEN_MENU.consumeClick()) {
			openMenu();
		}
		// Read any open trade menu before the bot closes it.
		PredictorState.tick(minecraft);
		RerollBot.tick(minecraft);
	}
}
