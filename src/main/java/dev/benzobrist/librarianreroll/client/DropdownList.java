package dev.benzobrist.librarianreroll.client;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/**
 * The open list of a dropdown. Vanilla has no dropdown widget: the closed dropdown is an ordinary button,
 * and pressing it has the screen open one of these under it. The screen draws it above everything else
 * and sends it input first; any click closes it, and a click on a row picks that row.
 */
final class DropdownList<T> {
	private static final int ROW = 12;
	private static final int MAX_ROWS = 10;
	private static final int BORDER_COLOR = 0xFFA0A0A0;
	private static final int BACKGROUND_COLOR = 0xF0101010;
	private static final int HIGHLIGHT_COLOR = 0xFF3A3A50;
	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int SELECTED_COLOR = 0xFFFFD866;
	private static final int SCROLLBAR_COLOR = 0xFF808080;

	private final List<T> values;
	private final Function<T, Component> label;
	private final Consumer<T> onSelect;
	private final int selected;
	private final int x;
	private final int y;
	private final int width;
	private final int rows;
	private int scroll;
	private int highlighted;
	private double lastMouseX = Double.NaN;
	private double lastMouseY = Double.NaN;

	DropdownList(AbstractWidget anchor, int screenHeight, List<T> values, T current, Function<T, Component> label, Consumer<T> onSelect) {
		this.values = values;
		this.label = label;
		this.onSelect = onSelect;
		this.selected = Math.max(0, values.indexOf(current));
		this.highlighted = this.selected;
		this.x = anchor.getX();
		this.width = anchor.getWidth();
		// Open downwards unless there's clearly more room above.
		int wanted = Math.min(values.size(), MAX_ROWS);
		int below = (screenHeight - 2 - anchor.getBottom()) / ROW;
		int above = (anchor.getY() - 2) / ROW;
		if (below >= wanted || below >= above) {
			this.rows = Math.max(1, Math.min(wanted, below));
			this.y = anchor.getBottom();
		} else {
			this.rows = Math.max(1, Math.min(wanted, above));
			this.y = anchor.getY() - this.rows * ROW;
		}
		this.scroll = Math.clamp(this.selected - this.rows / 2, 0, maxScroll());
	}

	private int maxScroll() {
		return Math.max(0, this.values.size() - this.rows);
	}

	boolean contains(double mouseX, double mouseY) {
		return mouseX >= this.x && mouseX < this.x + this.width && mouseY >= this.y && mouseY < this.y + this.rows * ROW;
	}

	/** Picks the row under the mouse, if any. */
	void click(double mouseX, double mouseY) {
		if (contains(mouseX, mouseY)) {
			int index = this.scroll + (int) ((mouseY - this.y) / ROW);
			if (index < this.values.size()) {
				this.onSelect.accept(this.values.get(index));
			}
		}
	}

	void scrollBy(double amount) {
		this.scroll = Math.clamp(this.scroll - (int) Math.signum(amount), 0, maxScroll());
	}

	void moveHighlight(int delta) {
		this.highlighted = Math.clamp(this.highlighted + delta, 0, this.values.size() - 1);
		showHighlighted();
	}

	void pickHighlighted() {
		this.onSelect.accept(this.values.get(this.highlighted));
	}

	/** Moves to the next entry starting with the typed letter, wrapping around. */
	void jumpTo(String typed) {
		String prefix = typed.toLowerCase(Locale.ROOT);
		for (int step = 1; step <= this.values.size(); step++) {
			int index = (this.highlighted + step) % this.values.size();
			if (this.label.apply(this.values.get(index)).getString().toLowerCase(Locale.ROOT).startsWith(prefix)) {
				this.highlighted = index;
				showHighlighted();
				return;
			}
		}
	}

	private void showHighlighted() {
		if (this.highlighted < this.scroll) {
			this.scroll = this.highlighted;
		} else if (this.highlighted >= this.scroll + this.rows) {
			this.scroll = this.highlighted - this.rows + 1;
		}
	}

	void extract(GuiGraphicsExtractor graphics, Font font, int mouseX, int mouseY) {
		// The mouse only takes over the highlight when it moves, so arrow keys work with it resting on the list.
		if ((mouseX != this.lastMouseX || mouseY != this.lastMouseY) && contains(mouseX, mouseY)) {
			this.highlighted = Math.min(this.values.size() - 1, this.scroll + (mouseY - this.y) / ROW);
		}
		this.lastMouseX = mouseX;
		this.lastMouseY = mouseY;

		int height = this.rows * ROW;
		boolean scrollbar = this.values.size() > this.rows;
		graphics.fill(this.x - 1, this.y - 1, this.x + this.width + 1, this.y + height + 1, BORDER_COLOR);
		graphics.fill(this.x, this.y, this.x + this.width, this.y + height, BACKGROUND_COLOR);
		int rowRight = this.x + this.width - (scrollbar ? 5 : 0);
		for (int i = 0; i < this.rows && this.scroll + i < this.values.size(); i++) {
			int index = this.scroll + i;
			int rowY = this.y + i * ROW;
			if (index == this.highlighted) {
				graphics.fill(this.x, rowY, rowRight, rowY + ROW, HIGHLIGHT_COLOR);
			}
			graphics.text(font, this.label.apply(this.values.get(index)), this.x + 4, rowY + 2, index == this.selected ? SELECTED_COLOR : TEXT_COLOR);
		}
		if (scrollbar) {
			int barHeight = Math.max(8, height * this.rows / this.values.size());
			int barY = this.y + (height - barHeight) * this.scroll / maxScroll();
			graphics.fill(this.x + this.width - 4, barY, this.x + this.width - 1, barY + barHeight, SCROLLBAR_COLOR);
		}
	}
}
