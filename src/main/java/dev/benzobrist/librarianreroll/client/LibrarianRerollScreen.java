package dev.benzobrist.librarianreroll.client;

import dev.benzobrist.librarianreroll.predict.LibrarianOffer;
import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LibrarianSequence;
import dev.benzobrist.librarianreroll.predict.SequenceTracker;
import dev.benzobrist.librarianreroll.predict.Target;
import dev.benzobrist.librarianreroll.predict.TradeTable;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.enchantment.Enchantment;
import org.jspecify.annotations.Nullable;

/**
 * The Librarian Reroll menu: the seed (typed in on a server, read from the world in singleplayer), where the
 * world is in its Librarian sequence, a row for adding a book to the target list (enchantment and level
 * dropdowns, a price cap), the list itself with how far away each target is, and the next few rolls.
 * Start closes the menu and runs {@link RerollBot} on the lectern you're looking at.
 */
public final class LibrarianRerollScreen extends Screen {
	private static final Identifier MENDING = Identifier.withDefaultNamespace("mending");
	private static final int MAX_PANEL_WIDTH = 400;
	private static final int MAX_PANEL_HEIGHT = 300;
	private static final int PAD = 8;
	private static final int LINE = 11;
	private static final int ROW = 10;
	private static final int TARGET_ROW = 13;
	private static final int BUTTON_HEIGHT = 20;
	private static final int MAX_TARGET_ROWS = 6;
	private static final int MIN_UPCOMING_ROWS = 2;
	// Offsets from the top of the panel.
	private static final int STATUS_Y = 40;
	private static final int ADD_ROW_Y = 62;
	private static final int PREVIEW_Y = 87;
	private static final int LIST_HEADER_Y = 99;
	private static final int LIST_Y = 111;
	private static final int LEVEL_WIDTH = 66;
	private static final int PRICE_WIDTH = 24;
	private static final int ADD_WIDTH = 40;
	private static final int REMOVE_SIZE = 12;
	private static final int TITLE_COLOR = 0xFFFFD866;
	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int MUTED_COLOR = 0xFFA0A0A0;
	private static final int GOOD_COLOR = 0xFF66DD66;
	private static final int WARN_COLOR = 0xFFFFCC44;
	private static final int BAD_COLOR = 0xFFFF6655;
	private static final int PANEL_COLOR = 0xD0101418;
	private static final int BORDER_COLOR = 0xFF5A4A2A;
	private static final int SOONEST_ROW_COLOR = 0x3066DD66;

	/** The add row's picks. */
	private Identifier enchantment;
	private int level;
	private int maxPrice;
	private int targetScroll;
	private @Nullable DropdownList<?> dropdown;

	public LibrarianRerollScreen() {
		super(Component.translatable("librarian-reroll.menu.title"));
		LibrarianRerollConfig.TargetEntry editor = LibrarianRerollConfig.get().editor;
		this.enchantment = Optional.ofNullable(editor.enchantment).map(Identifier::tryParse).orElse(MENDING);
		this.level = Math.max(1, editor.minLevel);
		this.maxPrice = Math.clamp(editor.maxPrice, 1, Target.MAX_PRICE);
	}

	private Target composed() {
		return new Target(this.enchantment, this.level, this.maxPrice);
	}

	private int panelWidth() {
		return Math.min(this.width - 8, MAX_PANEL_WIDTH);
	}

	private int panelHeight() {
		return Math.min(this.height - 8, MAX_PANEL_HEIGHT);
	}

	private int panelLeft() {
		return (this.width - panelWidth()) / 2;
	}

	private int panelTop() {
		return (this.height - panelHeight()) / 2;
	}

	/** Below the lists: the running line, the buttons and padding. */
	private static int bottomReserved() {
		return PAD + BUTTON_HEIGHT + 4 + LINE;
	}

	/** Target rows shown: every target if they fit, leaving room for a couple of upcoming rolls. */
	private int targetRows() {
		int middle = panelHeight() - LIST_Y - bottomReserved();
		int fit = (middle - 4 - LINE - MIN_UPCOMING_ROWS * ROW) / TARGET_ROW;
		return Math.clamp(TargetList.get().size(), 1, Math.max(1, Math.min(MAX_TARGET_ROWS, fit)));
	}

	private int upcomingY() {
		return panelTop() + LIST_Y + targetRows() * TARGET_ROW + 4;
	}

	private int upcomingRows() {
		return Math.clamp((panelTop() + panelHeight() - bottomReserved() - upcomingY() - LINE) / ROW, 0, 10);
	}

	private static List<TradeTable.Entry> sortedEntries(TradeTable table) {
		return table.entries().stream()
				.sorted(Comparator.comparing((TradeTable.Entry e) -> !e.id().equals(MENDING))
						.thenComparing(e -> e.holder().value().description().getString()))
				.toList();
	}

	@Override
	protected void init() {
		this.dropdown = null;
		int left = panelLeft();
		int top = panelTop();
		int inner = panelWidth() - 2 * PAD;
		if (!PredictorState.isSingleplayer()) {
			EditBox seedBox = new EditBox(this.font, left + PAD + 34, top + 21, inner - 34, 16, Component.translatable("librarian-reroll.menu.seed"));
			seedBox.setMaxLength(64);
			seedBox.setValue(PredictorState.savedSeedText());
			seedBox.setHint(Component.translatable("librarian-reroll.menu.seed_hint").withStyle(ChatFormatting.DARK_GRAY));
			seedBox.setResponder(PredictorState::setSeedText);
			addRenderableWidget(seedBox);
		}

		TradeTable table = PredictorState.tracker().table();
		if (table != null && table.size() > 0) {
			addTargetRow(table, left + PAD, top + ADD_ROW_Y, inner);
		}

		List<Target> targets = TargetList.get();
		int rows = targetRows();
		this.targetScroll = Math.clamp(this.targetScroll, 0, Math.max(0, targets.size() - rows));
		for (int i = 0; i < rows && this.targetScroll + i < targets.size(); i++) {
			int index = this.targetScroll + i;
			addRenderableWidget(Button.builder(Component.literal("×"), button -> {
				TargetList.remove(index);
				rebuildWidgets();
			}).bounds(left + panelWidth() - PAD - REMOVE_SIZE, top + LIST_Y + i * TARGET_ROW, REMOVE_SIZE, REMOVE_SIZE)
					.tooltip(Tooltip.create(Component.translatable("librarian-reroll.menu.remove"))).build());
		}

		// Start | Done while idle, Stop | Done while running, and Resume | Stop | Done while paused.
		int buttonY = top + panelHeight() - PAD - BUTTON_HEIGHT;
		int count = RerollBot.isPaused() ? 3 : 2;
		int width = (inner - 4 * (count - 1)) / count;
		int x = left + PAD;
		if (RerollBot.isPaused()) {
			addRenderableWidget(Button.builder(Component.translatable("librarian-reroll.menu.resume"), button -> {
				onClose();
				RerollBot.resume(this.minecraft);
			}).bounds(x, buttonY, width, BUTTON_HEIGHT).build());
			x += width + 4;
		}
		Button start = Button.builder(Component.translatable(RerollBot.isRunning() ? "librarian-reroll.menu.stop" : "librarian-reroll.menu.start"), button -> {
			if (RerollBot.isRunning()) {
				RerollBot.stop(this.minecraft, Component.translatable("librarian-reroll.bot.stopped"));
				rebuildWidgets();
			} else {
				onClose();
				RerollBot.start(this.minecraft);
			}
		}).bounds(x, buttonY, width, BUTTON_HEIGHT).build();
		start.active = RerollBot.isRunning() || table != null && !targets.isEmpty();
		if (!start.active) {
			start.setTooltip(Tooltip.create(Component.translatable("librarian-reroll.menu.start_needs_target")));
		}
		addRenderableWidget(start);
		x += width + 4;
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
				.bounds(x, buttonY, width, BUTTON_HEIGHT).build());
	}

	/** Enchantment dropdown, level dropdown (only that enchantment's levels), price cap, Add. */
	private void addTargetRow(TradeTable table, int x, int y, int inner) {
		List<TradeTable.Entry> entries = sortedEntries(table);
		if (table.byId(this.enchantment).isEmpty()) {
			this.enchantment = entries.getFirst().id();
		}
		TradeTable.Entry entry = table.byId(this.enchantment).orElseThrow();
		this.level = Math.clamp(this.level, entry.minLevel(), entry.maxLevel());
		int labelWidth = this.font.width(Component.translatable("librarian-reroll.menu.max_price"));
		int enchantmentWidth = inner - (4 + LEVEL_WIDTH + 6 + labelWidth + 4 + PRICE_WIDTH + 4 + ADD_WIDTH);

		addRenderableWidget(Button.builder(dropdownLabel(entry.holder().value().description()), button ->
				openDropdown(button, entries, entry, e -> e.holder().value().description(), picked -> {
					this.enchantment = picked.id();
					rebuildWidgets();
				})).bounds(x, y, enchantmentWidth, BUTTON_HEIGHT).build());
		x += enchantmentWidth + 4;

		List<Integer> levels = IntStream.rangeClosed(entry.minLevel(), entry.maxLevel()).boxed().toList();
		Button levelButton = Button.builder(dropdownLabel(levelLabel(this.level, entry)), button ->
				openDropdown(button, levels, this.level, l -> levelLabel(l, entry), picked -> {
					this.level = picked;
					rebuildWidgets();
				})).bounds(x, y, LEVEL_WIDTH, BUTTON_HEIGHT).build();
		levelButton.active = levels.size() > 1;
		addRenderableWidget(levelButton);
		x += LEVEL_WIDTH + 6 + labelWidth + 4;

		EditBox priceBox = new EditBox(this.font, x, y + 2, PRICE_WIDTH, 16, Component.translatable("librarian-reroll.menu.max_price"));
		priceBox.setMaxLength(2);
		priceBox.setValue(Integer.toString(this.maxPrice));
		priceBox.setResponder(text -> {
			try {
				this.maxPrice = Math.clamp(Integer.parseInt(text.trim()), 1, Target.MAX_PRICE);
			} catch (NumberFormatException e) {
				this.maxPrice = Target.MAX_PRICE;
			}
		});
		addRenderableWidget(priceBox);
		x += PRICE_WIDTH + 4;

		addRenderableWidget(Button.builder(Component.translatable("librarian-reroll.menu.add"), button -> {
			TargetList.add(composed());
			saveEditor();
			rebuildWidgets();
		}).bounds(x, y, ADD_WIDTH, BUTTON_HEIGHT).build());
	}

	private static Component dropdownLabel(Component value) {
		return Component.empty().append(value).append(" ▼");
	}

	private <T> void openDropdown(AbstractWidget anchor, List<T> values, T current, Function<T, Component> label, Consumer<T> onSelect) {
		this.dropdown = new DropdownList<>(anchor, this.height, values, current, label, onSelect);
	}

	private static Component levelLabel(int level, TradeTable.Entry entry) {
		MutableComponent label = Component.translatable("librarian-reroll.menu.level_value", Component.translatable("enchantment.level." + level));
		return level < entry.maxLevel() ? label.append("+") : label;
	}

	private void saveEditor() {
		LibrarianRerollConfig config = LibrarianRerollConfig.get();
		config.editor = new LibrarianRerollConfig.TargetEntry(this.enchantment.toString(), this.level, this.maxPrice);
		config.save();
	}

	@Override
	public void removed() {
		// Also writes the seed typed in for this server.
		saveEditor();
		super.removed();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// An open dropdown gets input first and closes on any click.

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (this.dropdown != null) {
			DropdownList<?> open = this.dropdown;
			this.dropdown = null;
			open.click(event.x(), event.y());
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.dropdown != null) {
			if (this.dropdown.contains(mouseX, mouseY)) {
				this.dropdown.scrollBy(scrollY);
			}
			return true;
		}
		int top = panelTop() + LIST_Y;
		int bottom = top + targetRows() * TARGET_ROW;
		if (mouseY >= top && mouseY < bottom && TargetList.get().size() > targetRows()) {
			this.targetScroll -= (int) Math.signum(scrollY);
			rebuildWidgets();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.dropdown != null) {
			if (event.isEscape()) {
				this.dropdown = null;
			} else if (event.isUp()) {
				this.dropdown.moveHighlight(-1);
			} else if (event.isDown()) {
				this.dropdown.moveHighlight(1);
			} else if (event.isConfirmation()) {
				DropdownList<?> open = this.dropdown;
				this.dropdown = null;
				open.pickHighlighted();
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (this.dropdown != null) {
			this.dropdown.jumpTo(event.codepointAsString());
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// The panel goes under the widgets and an open dropdown over them, so widgets under it don't light up.
		extractPanel(graphics);
		boolean overDropdown = this.dropdown != null && this.dropdown.contains(mouseX, mouseY);
		super.extractRenderState(graphics, overDropdown ? -1 : mouseX, overDropdown ? -1 : mouseY, partialTick);
		if (this.dropdown != null) {
			graphics.nextStratum();
			this.dropdown.extract(graphics, this.font, mouseX, mouseY);
		}
	}

	private void extractPanel(GuiGraphicsExtractor graphics) {
		int left = panelLeft();
		int top = panelTop();
		int width = panelWidth();
		int height = panelHeight();
		int x = left + PAD;
		int right = left + width - PAD;
		graphics.fill(left - 1, top - 1, left + width + 1, top + height + 1, BORDER_COLOR);
		graphics.fill(left, top, left + width, top + height, PANEL_COLOR);
		graphics.centeredText(this.font, this.title, this.width / 2, top + PAD, TITLE_COLOR);

		SequenceTracker tracker = PredictorState.tracker();
		if (PredictorState.isSingleplayer()) {
			MutableComponent seed = tracker.mode() == SequenceTracker.Mode.LIVE
					? Component.translatable("librarian-reroll.menu.seed_live", Long.toString(tracker.seed()))
					: Component.translatable("librarian-reroll.menu.seed_reading");
			graphics.text(this.font, seed, x, top + 25, MUTED_COLOR);
		} else {
			graphics.text(this.font, Component.translatable("librarian-reroll.menu.seed"), x, top + 25, TEXT_COLOR);
		}
		Status status = status(tracker);
		graphics.text(this.font, status.text(), x, top + STATUS_Y, status.color());
		Component last = lastRollLine();
		if (last != null) {
			graphics.text(this.font, last, x, top + STATUS_Y + 10, MUTED_COLOR);
		}

		if (tracker.table() != null) {
			Component priceLabel = Component.translatable("librarian-reroll.menu.max_price");
			int priceX = right - ADD_WIDTH - 4 - PRICE_WIDTH - 4 - this.font.width(priceLabel);
			graphics.text(this.font, priceLabel, priceX, top + ADD_ROW_Y + 6, TEXT_COLOR);
		}

		Forecast.Start start = PredictorState.tradeRebalanceEnabled() ? null : Forecast.start();
		if (start != null) {
			graphics.text(this.font, previewLine(start, width - 2 * PAD), x, top + PREVIEW_Y, start.preview() ? MUTED_COLOR : GOOD_COLOR);
		}
		extractTargets(graphics, start, x, right, top);
		if (start != null) {
			extractUpcoming(graphics, start, x);
		}

		if (RerollBot.isRunning()) {
			Component running = RerollBot.isPaused()
					? Component.translatable("librarian-reroll.menu.paused", RerollBot.rerolls(), RerollBot.pauseReason())
					: Component.translatable("librarian-reroll.menu.running", RerollBot.rerolls());
			graphics.centeredText(this.font, running, this.width / 2, top + height - PAD - BUTTON_HEIGHT - LINE, WARN_COLOR);
		}
	}

	/** How far away the add row's book is, then cheaper ones further on, as much as fits. */
	private Component previewLine(Forecast.Start start, int maxWidth) {
		Target target = composed();
		LibrarianSequence.Hit hit = Forecast.next(start, target);
		MutableComponent line = start.preview() ? Component.translatable("librarian-reroll.menu.preview").append(" ") : Component.empty();
		int nextPrice = Integer.MAX_VALUE;
		if (hit == null) {
			return line.append(Component.translatable("librarian-reroll.menu.next_none", String.format("%,d", Forecast.LOOKAHEAD))
					.withStyle(ChatFormatting.RED));
		}
		LibrarianOffer offer = LibrarianRoll.decode(-1, hit.roll(), start.table()).matching(target);
		if (offer != null) {
			nextPrice = offer.price();
		}
		line.append(Component.translatable(hit.offset() == 0 ? "librarian-reroll.menu.next_now" : "librarian-reroll.menu.next_in",
				String.format("%,d", hit.offset() + 1), describeOffer(offer)));
		Target anyPrice = new Target(target.enchantment(), target.minLevel(), Target.MAX_PRICE);
		boolean first = true;
		for (LibrarianSequence.Hit step : Forecast.cheaper(start, target)) {
			LibrarianOffer cheaper = LibrarianRoll.decode(-1, step.roll(), start.table()).matching(anyPrice);
			if (cheaper == null || cheaper.price() >= nextPrice) {
				continue;
			}
			Component part = Component.literal(first ? " · " : ", ").append(first
					? Component.translatable("librarian-reroll.menu.cheapest_first", cheaper.price(), String.format("%,d", step.offset() + 1))
					: Component.translatable("librarian-reroll.menu.cheapest_step", cheaper.price(), String.format("%,d", step.offset() + 1)))
					.withStyle(ChatFormatting.GRAY);
			if (this.font.width(line) + this.font.width(part) > maxWidth) {
				break;
			}
			line.append(part);
			first = false;
		}
		return line;
	}

	private void extractTargets(GuiGraphicsExtractor graphics, Forecast.@Nullable Start start, int x, int right, int top) {
		List<Target> targets = TargetList.get();
		LibrarianSequence.Hit[] hits = start == null ? new LibrarianSequence.Hit[targets.size()] : Forecast.nextEach(start, targets);
		int soonest = Forecast.soonest(hits);
		MutableComponent header = Component.translatable("librarian-reroll.menu.targets", targets.size());
		if (targets.isEmpty()) {
			header.append(" ").append(Component.translatable("librarian-reroll.menu.targets_empty").withStyle(ChatFormatting.GRAY));
		} else if (soonest >= 0 && start != null && !start.preview()) {
			header.append(" ").append(Component.translatable("librarian-reroll.menu.targets_first", String.format("%,d", hits[soonest].offset() + 1))
					.withStyle(ChatFormatting.GREEN));
		}
		if (targets.size() > targetRows()) {
			header.append(" ").append(Component.translatable("librarian-reroll.menu.targets_scroll").withStyle(ChatFormatting.DARK_GRAY));
		}
		graphics.text(this.font, header, x, top + LIST_HEADER_Y, TEXT_COLOR);

		int rows = targetRows();
		for (int i = 0; i < rows && this.targetScroll + i < targets.size(); i++) {
			int index = this.targetScroll + i;
			int rowY = top + LIST_Y + i * TARGET_ROW;
			if (index == soonest) {
				graphics.fill(x - 2, rowY, right - REMOVE_SIZE - 2, rowY + REMOVE_SIZE, SOONEST_ROW_COLOR);
			}
			graphics.text(this.font, describeTargetShort(targets.get(index)), x, rowY + 2, TEXT_COLOR);
			LibrarianSequence.Hit hit = hits[index];
			Component distance;
			int color;
			if (start == null) {
				continue;
			} else if (hit == null) {
				distance = Component.translatable("librarian-reroll.menu.target_never");
				color = BAD_COLOR;
			} else {
				LibrarianOffer offer = LibrarianRoll.decode(-1, hit.roll(), start.table()).matching(targets.get(index));
				distance = Component.translatable("librarian-reroll.menu.target_in", String.format("%,d", hit.offset() + 1), offer == null ? "?" : offer.price());
				color = start.preview() ? MUTED_COLOR : index == soonest ? GOOD_COLOR : TEXT_COLOR;
			}
			graphics.text(this.font, distance, right - REMOVE_SIZE - 6 - this.font.width(distance), rowY + 2, color);
		}
	}

	private void extractUpcoming(GuiGraphicsExtractor graphics, Forecast.Start start, int x) {
		int rows = upcomingRows();
		if (rows == 0) {
			return;
		}
		int y = upcomingY();
		graphics.text(this.font, Component.translatable(start.preview() ? "librarian-reroll.menu.upcoming_preview" : "librarian-reroll.menu.upcoming"),
				x, y, TEXT_COLOR);
		y += LINE;
		List<Target> targets = TargetList.get();
		for (LibrarianRoll roll : Forecast.upcoming(start, rows)) {
			String index = roll.index() < 0 ? "?" : String.format("#%,d", roll.index());
			boolean wanted = targets.stream().anyMatch(roll::matches);
			graphics.text(this.font, Component.literal(index), x + 4, y, MUTED_COLOR);
			graphics.text(this.font, describeRoll(roll), x + 64, y, wanted ? GOOD_COLOR : TEXT_COLOR);
			y += ROW;
		}
	}

	private record Status(Component text, int color) {
	}

	private static Status status(SequenceTracker tracker) {
		if (PredictorState.tradeRebalanceEnabled()) {
			return new Status(Component.translatable("librarian-reroll.status.rebalance"), BAD_COLOR);
		}
		if (tracker.table() == null) {
			return new Status(Component.translatable("librarian-reroll.status.no_table"), BAD_COLOR);
		}
		return switch (tracker.mode()) {
			case NO_SEED -> new Status(Component.translatable("librarian-reroll.status.no_seed"), WARN_COLOR);
			case LIVE -> tracker.cursorIndex() >= 0
					? new Status(Component.translatable("librarian-reroll.status.live", String.format("%,d", tracker.cursorIndex())), GOOD_COLOR)
					: new Status(Component.translatable(tracker.isSearching() ? "librarian-reroll.status.live_counting" : "librarian-reroll.status.live_far"), GOOD_COLOR);
			case SYNCED -> new Status(Component.translatable("librarian-reroll.status.synced", String.format("%,d", tracker.cursorIndex())), GOOD_COLOR);
			case UNVERIFIED -> new Status(Component.translatable("librarian-reroll.status.unverified", String.format("%,d", tracker.cursorIndex())), WARN_COLOR);
			case UNSYNCED -> {
				if (tracker.isSearching()) {
					yield new Status(Component.translatable("librarian-reroll.status.searching", tracker.observationCount()), WARN_COLOR);
				}
				if (tracker.lastCandidates() == 0) {
					yield new Status(Component.translatable("librarian-reroll.status.no_match", String.format("%,d", SequenceTracker.FULL_SEARCH)), BAD_COLOR);
				}
				if (tracker.lastCandidates() > 1) {
					yield new Status(Component.translatable("librarian-reroll.status.ambiguous", tracker.observationCount()), WARN_COLOR);
				}
				yield new Status(Component.translatable("librarian-reroll.status.unsynced"), WARN_COLOR);
			}
		};
	}

	private static @Nullable Component lastRollLine() {
		LibrarianRoll roll = PredictorState.lastRoll();
		if (roll == null) {
			return null;
		}
		MutableComponent line = Component.translatable("librarian-reroll.menu.last_roll", describeRoll(roll));
		SequenceTracker.Observation observation = PredictorState.lastObservation();
		if (observation == SequenceTracker.Observation.MATCHED) {
			line.append(" ").append(Component.translatable("librarian-reroll.menu.last_matched").withStyle(ChatFormatting.GREEN));
		} else if (observation == SequenceTracker.Observation.MISMATCH) {
			line.append(" ").append(Component.translatable("librarian-reroll.menu.last_mismatch").withStyle(ChatFormatting.RED));
		}
		return line;
	}

	public static Component describeRoll(LibrarianRoll roll) {
		return Component.empty().append(describeOfferShort(roll.first())).append("  ·  ").append(describeOfferShort(roll.second()));
	}

	/** "Mending (20)", "Paper", "Bookshelf". */
	public static Component describeOfferShort(LibrarianOffer offer) {
		return switch (offer.kind()) {
			case PAPER -> Component.translatable("librarian-reroll.offer.paper_short");
			case BOOKSHELF -> Component.translatable("librarian-reroll.offer.bookshelf_short");
			case BOOK -> Component.translatable("librarian-reroll.offer.book_short", enchantmentName(offer), offer.price());
		};
	}

	/** "Mending for 20 emeralds". */
	public static Component describeOffer(@Nullable LibrarianOffer offer) {
		if (offer == null) {
			return Component.literal("?");
		}
		return offer.isBook()
				? Component.translatable("librarian-reroll.offer.book", enchantmentName(offer), offer.price())
				: describeOfferShort(offer);
	}

	private static Component enchantmentName(LibrarianOffer offer) {
		return offer.enchantment() == null ? Component.literal("?") : Enchantment.getFullname(offer.enchantment().holder(), offer.level());
	}

	/** "Unbreaking II+", with the + when higher levels count too. */
	private static Component targetName(Target target) {
		TradeTable table = PredictorState.tracker().table();
		Optional<TradeTable.Entry> entry = table == null ? Optional.empty() : table.byId(target.enchantment());
		return entry.<Component>map(e -> {
			MutableComponent full = Enchantment.getFullname(e.holder(), target.minLevel()).copy();
			return target.minLevel() < e.maxLevel() ? full.append("+") : full;
		}).orElse(Component.literal(target.enchantment().toString()));
	}

	/** "Unbreaking II+ for at most 20 emeralds". */
	public static Component describeTarget(Target target) {
		return Component.translatable("librarian-reroll.target", targetName(target), target.maxPrice());
	}

	/** "Unbreaking II+ ≤ 20 em". */
	public static Component describeTargetShort(Target target) {
		return Component.translatable("librarian-reroll.target.short", targetName(target), target.maxPrice());
	}
}
