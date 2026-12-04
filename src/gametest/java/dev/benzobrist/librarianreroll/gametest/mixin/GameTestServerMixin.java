package dev.benzobrist.librarianreroll.gametest.mixin;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTestServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The test server turns on every built-in data pack, Trade Rebalance included, which replaces the
 * novice Librarian trades. The predictor is for normal trades, so the tests run without it.
 */
@Mixin(GameTestServer.class)
public class GameTestServerMixin {
	@ModifyArg(method = "create", index = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/DataPackConfig;<init>(Ljava/util/List;Ljava/util/List;)V"))
	private static List<String> librarianreroll$withoutTradeRebalance(List<String> enabled) {
		List<String> kept = new ArrayList<>(enabled);
		kept.remove("trade_rebalance");
		return kept;
	}
}
