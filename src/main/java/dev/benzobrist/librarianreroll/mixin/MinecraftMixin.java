package dev.benzobrist.librarianreroll.mixin;

import dev.benzobrist.librarianreroll.client.RerollBot;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla calls {@code stopDestroyBlock()} every tick the attack key is up, which would reset the
 * bot's mining progress on the lectern each tick. While the bot is breaking it, the bot does the mining.
 */
@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void librarianreroll$letTheBotMine(boolean down, CallbackInfo ci) {
		if (RerollBot.isBreaking()) {
			ci.cancel();
		}
	}
}
