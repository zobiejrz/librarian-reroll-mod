package dev.benzobrist.librarianreroll.client;

import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LibrarianSequence;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Two lines in the top-left corner while the bot runs: progress (or why it paused), and the roll it last saw. */
public final class RerollHud {
	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int MUTED_COLOR = 0xFFB0B0B0;
	private static final int PAUSED_COLOR = 0xFFFFCC44;
	private static final int BACKGROUND = 0x80000000;

	private RerollHud() {
	}

	public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!RerollBot.isRunning()) {
			return;
		}
		LibrarianSequence.Hit hit = RerollBot.predictedHit();
		Component progress;
		if (RerollBot.isPaused()) {
			progress = Component.translatable("librarian-reroll.hud.paused", RerollBot.rerolls(), RerollBot.pauseReason(), LibrarianRerollClient.menuKey());
		} else if (hit == null) {
			progress = Component.translatable("librarian-reroll.hud.progress", RerollBot.rerolls(), RerollBot.targetSummary());
		} else {
			progress = Component.translatable("librarian-reroll.hud.progress_predicted", RerollBot.rerolls(), String.format("%,d", hit.offset() + 1),
					RerollBot.targetSummary());
		}
		LibrarianRoll last = RerollBot.lastRoll();
		Component lastLine = last == null ? null : Component.translatable("librarian-reroll.hud.last", LibrarianRerollScreen.describeRoll(last));

		int width = minecraft.font.width(progress);
		if (lastLine != null) {
			width = Math.max(width, minecraft.font.width(lastLine));
		}
		int lines = lastLine == null ? 1 : 2;
		graphics.fill(2, 2, 2 + width + 6, 2 + lines * 11 + 3, BACKGROUND);
		graphics.text(minecraft.font, progress, 5, 5, RerollBot.isPaused() ? PAUSED_COLOR : TEXT_COLOR);
		if (lastLine != null) {
			graphics.text(minecraft.font, lastLine, 5, 16, MUTED_COLOR);
		}
	}
}
