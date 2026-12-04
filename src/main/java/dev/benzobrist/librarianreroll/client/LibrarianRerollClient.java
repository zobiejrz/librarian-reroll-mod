package dev.benzobrist.librarianreroll.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;

public final class LibrarianRerollClient implements ClientModInitializer {
	public static final String MOD_ID = "librarian-reroll";
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, MOD_ID));
	private static final KeyMapping OPEN_MENU = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.librarian-reroll.menu",
			InputConstants.KEY_J,
			CATEGORY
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

	private static void tick(Minecraft minecraft) {
		while (OPEN_MENU.consumeClick()) {
			if (minecraft.gui.screen() == null) {
				minecraft.gui.setScreen(new LibrarianRerollScreen());
			}
		}
		// Read any open trade menu before the bot closes it.
		PredictorState.tick(minecraft);
		RerollBot.tick(minecraft);
	}
}
