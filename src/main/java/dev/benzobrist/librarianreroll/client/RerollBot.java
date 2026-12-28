package dev.benzobrist.librarianreroll.client;

import dev.benzobrist.librarianreroll.predict.LibrarianOffer;
import dev.benzobrist.librarianreroll.predict.LibrarianRoll;
import dev.benzobrist.librarianreroll.predict.LibrarianSequence;
import dev.benzobrist.librarianreroll.predict.OfferReader;
import dev.benzobrist.librarianreroll.predict.Target;
import dev.benzobrist.librarianreroll.predict.TradeTable;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Rerolls one villager's novice Librarian trades until they include a book from the target list: break the
 * lectern, wait for the villager to lose its job, place the lectern, wait for it to take the job,
 * open its trades (which also makes the server roll them right away), read them, repeat.
 *
 * <p>Everything goes through the normal client controls, so it works on any server, but it can't
 * be faster than the villager's own AI: the job claim takes a second or two however fast the
 * clicking is. What it saves is the clicking, the reading, and never stopping.
 */
public final class RerollBot {
	public enum Phase {
		IDLE,
		PLACE,
		WAIT_EMPLOYED,
		OPEN_TRADES,
		WAIT_OFFERS,
		BREAK,
		WAIT_UNEMPLOYED
	}

	private static final int PLACE_TIMEOUT = 20 * 5;
	private static final int EMPLOY_TIMEOUT = 20 * 30;
	private static final int OFFERS_TIMEOUT = 20 * 3;
	private static final int BREAK_TIMEOUT = 20 * 10;
	private static final int UNEMPLOY_TIMEOUT = 20 * 20;
	private static final int OPEN_ATTEMPTS = 3;
	/** How far from the lectern to look for the villager when starting. */
	private static final double VILLAGER_RANGE = 4.0;
	private static final int HOTBAR_SIZE = Inventory.getSelectionSize();

	private static Phase phase = Phase.IDLE;
	private static BlockPos lecternPos = BlockPos.ZERO;
	/** The block the lectern is placed against, and the face clicked. */
	private static BlockPos againstPos = BlockPos.ZERO;
	private static Direction againstFace = Direction.UP;
	private static int villagerId = -1;
	private static int phaseTicks;
	private static int cooldown;
	private static int rerolls;
	private static int openAttempts;
	private static int lecternSlot = -1;
	/** Whether the offers about to be read were rolled during this run (not there before it started). */
	private static boolean freshRoll;
	private static @Nullable LibrarianRoll lastRoll;
	/** Waiting for the player, e.g. to swap a worn-out axe; the run keeps its place. */
	private static boolean paused;
	private static @Nullable Component pauseReason;

	private RerollBot() {
	}

	public static boolean isRunning() {
		return phase != Phase.IDLE;
	}

	public static Phase phase() {
		return phase;
	}

	public static boolean isPaused() {
		return paused;
	}

	public static @Nullable Component pauseReason() {
		return pauseReason;
	}

	/** Mining the lectern this tick, so vanilla's attack handling should leave the block alone. */
	public static boolean isBreaking() {
		return phase == Phase.BREAK && !paused;
	}

	public static int rerolls() {
		return rerolls;
	}

	/** One target's description, or how many there are. */
	public static Component targetSummary() {
		List<Target> targets = TargetList.get();
		return targets.size() == 1 ? LibrarianRerollScreen.describeTarget(targets.getFirst())
				: Component.translatable("librarian-reroll.targets.count", targets.size());
	}

	public static @Nullable LibrarianRoll lastRoll() {
		return lastRoll;
	}

	/** Starts on the lectern the player is looking at (or the spot they're looking at for one). */
	public static void start(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (player == null || level == null || minecraft.gameMode == null) {
			return;
		}
		if (PredictorState.tracker().table() == null) {
			fail(player, "librarian-reroll.bot.no_table");
			return;
		}
		if (TargetList.get().isEmpty()) {
			fail(player, "librarian-reroll.bot.no_targets");
			return;
		}
		if (!(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
			fail(player, "librarian-reroll.bot.look_at_lectern");
			return;
		}
		if (level.getBlockState(hit.getBlockPos()).is(Blocks.LECTERN)) {
			lecternPos = hit.getBlockPos();
			if (!findSupport(level)) {
				fail(player, "librarian-reroll.bot.no_support");
				return;
			}
		} else {
			lecternPos = hit.getBlockPos().relative(hit.getDirection());
			againstPos = hit.getBlockPos();
			againstFace = hit.getDirection();
			if (!level.getBlockState(lecternPos).canBeReplaced()) {
				fail(player, "librarian-reroll.bot.look_at_lectern");
				return;
			}
		}
		Villager villager = findVillager(level);
		if (villager == null) {
			fail(player, "librarian-reroll.bot.no_villager");
			return;
		}
		if (villager.getVillagerData().level() > 1) {
			fail(player, "librarian-reroll.bot.locked");
			return;
		}
		boolean librarian = villager.getVillagerData().profession().is(VillagerProfession.LIBRARIAN);
		if (!librarian && !villager.getVillagerData().profession().is(VillagerProfession.NONE)) {
			fail(player, "librarian-reroll.bot.other_job");
			return;
		}
		BlockState lectern = Blocks.LECTERN.defaultBlockState();
		int wornTool = wornToolSlot(player.getInventory(), lectern);
		if (bestToolSlot(player.getInventory(), lectern) < 0 && wornTool >= 0) {
			ItemStack worn = player.getInventory().getItem(wornTool);
			fail(player, "librarian-reroll.bot.worn_tool", worn.getHoverName(), durabilityLeft(worn));
			return;
		}
		lecternSlot = findHotbar(player.getInventory(), Items.LECTERN);
		boolean placed = isLectern(level);
		if (!placed && lecternSlot < 0 && pullLecternIntoHotbar(minecraft, player) < 0) {
			fail(player, "librarian-reroll.bot.no_lecterns");
			return;
		}

		villagerId = villager.getId();
		rerolls = 0;
		lastRoll = null;
		openAttempts = 0;
		freshRoll = false;
		paused = false;
		pauseReason = null;
		if (placed) {
			setPhase(librarian ? Phase.OPEN_TRADES : Phase.WAIT_EMPLOYED);
		} else {
			setPhase(librarian ? Phase.WAIT_UNEMPLOYED : Phase.PLACE);
		}
		if (bestToolSlot(player.getInventory(), lectern) < 0) {
			player.sendSystemMessage(prefix().append(Component.translatable("librarian-reroll.bot.no_axe").withStyle(ChatFormatting.YELLOW)));
		}
		player.sendSystemMessage(prefix().append(Component.translatable("librarian-reroll.bot.started", targetSummary(), LibrarianRerollClient.menuKey())));
	}

	public static void stop(Minecraft minecraft, @Nullable Component reason) {
		if (phase == Phase.IDLE) {
			return;
		}
		phase = Phase.IDLE;
		paused = false;
		pauseReason = null;
		if (minecraft.gameMode != null && minecraft.gameMode.isDestroying()) {
			minecraft.gameMode.stopDestroyBlock();
		}
		if (reason != null && minecraft.player != null) {
			minecraft.player.sendSystemMessage(prefix().append(reason));
		}
	}

	/**
	 * Holds the run where it is until {@link #resume}, with a chime so an AFK player notices.
	 * {@code message} goes to chat; {@code reason} is the short form for the HUD and menu.
	 */
	private static void pause(Minecraft minecraft, Component message, Component reason) {
		paused = true;
		pauseReason = reason;
		if (minecraft.gameMode != null && minecraft.gameMode.isDestroying()) {
			minecraft.gameMode.stopDestroyBlock();
		}
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL, 1.0F));
		if (minecraft.player != null) {
			minecraft.player.sendSystemMessage(prefix().append(message.copy().withStyle(ChatFormatting.YELLOW)));
		}
	}

	public static void resume(Minecraft minecraft) {
		if (!paused) {
			return;
		}
		paused = false;
		pauseReason = null;
		// The wait doesn't count against the step's timeout.
		phaseTicks = 0;
		if (minecraft.player != null) {
			minecraft.player.sendSystemMessage(prefix().append(Component.translatable("librarian-reroll.bot.resumed")));
		}
	}

	/** Silently forget the run, e.g. on disconnect. */
	public static void reset() {
		phase = Phase.IDLE;
		paused = false;
		pauseReason = null;
	}

	private static void fail(LocalPlayer player, String key, Object... args) {
		player.sendSystemMessage(prefix().append(Component.translatable(key, args).withStyle(ChatFormatting.RED)));
	}

	private static void stopWith(Minecraft minecraft, String key, Object... args) {
		stop(minecraft, Component.translatable(key, args).withStyle(ChatFormatting.RED));
	}

	public static net.minecraft.network.chat.MutableComponent prefix() {
		return Component.literal("[Librarian Reroll] ").withStyle(ChatFormatting.GOLD);
	}

	private static void setPhase(Phase next) {
		phase = next;
		phaseTicks = 0;
	}

	public static void tick(Minecraft minecraft) {
		if (phase == Phase.IDLE) {
			return;
		}
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		MultiPlayerGameMode gameMode = minecraft.gameMode;
		if (player == null || level == null || gameMode == null) {
			reset();
			return;
		}
		// While paused the player may walk off to fetch an axe; the checks below run again on resume.
		if (paused) {
			return;
		}
		// Chat, the pause menu or this mod's menu pause the run; the villager's trade menu is part of it.
		if (minecraft.gui.screen() != null && !(minecraft.gui.screen() instanceof MerchantScreen)) {
			return;
		}
		if (!(level.getEntity(villagerId) instanceof Villager villager) || !villager.isAlive()) {
			stopWith(minecraft, "librarian-reroll.bot.lost_villager");
			return;
		}
		if (!player.isWithinBlockInteractionRange(lecternPos, 0.0)) {
			stopWith(minecraft, "librarian-reroll.bot.too_far");
			return;
		}
		phaseTicks++;
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		switch (phase) {
			case PLACE -> place(minecraft, player, level, gameMode, villager);
			case WAIT_EMPLOYED -> waitEmployed(minecraft, level, villager);
			case OPEN_TRADES -> openTrades(minecraft, player, gameMode, villager);
			case WAIT_OFFERS -> waitOffers(minecraft, player);
			case BREAK -> breakLectern(minecraft, player, level, gameMode);
			case WAIT_UNEMPLOYED -> waitUnemployed(minecraft, level, villager);
			default -> {
			}
		}
	}

	private static void place(Minecraft minecraft, LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, Villager villager) {
		if (isLectern(level)) {
			setPhase(Phase.WAIT_EMPLOYED);
			return;
		}
		if (!villager.getVillagerData().profession().is(VillagerProfession.NONE)) {
			setPhase(Phase.WAIT_UNEMPLOYED);
			return;
		}
		if (phaseTicks > PLACE_TIMEOUT) {
			stopWith(minecraft, "librarian-reroll.bot.cant_place");
			return;
		}
		if (!level.getBlockState(lecternPos).canBeReplaced()) {
			stopWith(minecraft, "librarian-reroll.bot.spot_blocked");
			return;
		}
		Inventory inventory = player.getInventory();
		if (lecternSlot < 0 || !inventory.getItem(lecternSlot).is(Items.LECTERN)) {
			lecternSlot = findHotbar(inventory, Items.LECTERN);
		}
		if (lecternSlot < 0) {
			pullLecternIntoHotbar(minecraft, player);
			cooldown = 2;
			if (findHotbar(inventory, Items.LECTERN) < 0 && phaseTicks > 10) {
				stopWith(minecraft, "librarian-reroll.bot.no_lecterns");
			}
			return;
		}
		inventory.setSelectedSlot(lecternSlot);
		Vec3 hitPoint = Vec3.atCenterOf(againstPos).add(againstFace.getStepX() * 0.5, againstFace.getStepY() * 0.5, againstFace.getStepZ() * 0.5);
		player.lookAt(EntityAnchorArgument.Anchor.EYES, hitPoint);
		ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
		InteractionResult result = gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(hitPoint, againstFace, againstPos, false));
		if (result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
			player.swing(InteractionHand.MAIN_HAND, held.getInteractAnimation(), false);
		}
		// If the villager stood in the way, try again shortly.
		cooldown = Math.max(4, actionDelay());
	}

	private static void waitEmployed(Minecraft minecraft, ClientLevel level, Villager villager) {
		if (!isLectern(level)) {
			setPhase(Phase.PLACE);
			return;
		}
		var profession = villager.getVillagerData().profession();
		if (profession.is(VillagerProfession.LIBRARIAN)) {
			openAttempts = 0;
			freshRoll = true;
			setPhase(Phase.OPEN_TRADES);
			cooldown = actionDelay();
		} else if (!profession.is(VillagerProfession.NONE)) {
			stopWith(minecraft, "librarian-reroll.bot.other_job");
		} else if (phaseTicks > EMPLOY_TIMEOUT) {
			stopWith(minecraft, "librarian-reroll.bot.not_employed");
		}
	}

	private static void openTrades(Minecraft minecraft, LocalPlayer player, MultiPlayerGameMode gameMode, Villager villager) {
		if (minecraft.gui.screen() instanceof MerchantScreen) {
			setPhase(Phase.WAIT_OFFERS);
			return;
		}
		if (!player.isWithinEntityInteractionRange(villager, 0.0)) {
			if (phaseTicks > OFFERS_TIMEOUT * 5) {
				stopWith(minecraft, "librarian-reroll.bot.villager_out_of_reach");
			}
			return;
		}
		Vec3 aim = villager.getBoundingBox().getCenter();
		player.lookAt(EntityAnchorArgument.Anchor.EYES, aim);
		PredictorState.noteInteraction(villager.getId());
		ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
		InteractionResult result = gameMode.interact(player, villager, new EntityHitResult(villager, aim), InteractionHand.MAIN_HAND);
		if (result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
			player.swing(InteractionHand.MAIN_HAND, held.getInteractAnimation(), false);
		}
		openAttempts++;
		setPhase(Phase.WAIT_OFFERS);
	}

	private static void waitOffers(Minecraft minecraft, LocalPlayer player) {
		if (!(minecraft.gui.screen() instanceof MerchantScreen screen) || screen.getMenu().getOffers().isEmpty()) {
			if (phaseTicks > OFFERS_TIMEOUT) {
				if (openAttempts >= OPEN_ATTEMPTS) {
					stopWith(minecraft, "librarian-reroll.bot.no_menu");
				} else {
					setPhase(Phase.OPEN_TRADES);
				}
			}
			return;
		}
		MerchantMenu menu = screen.getMenu();
		if (menu.getTraderLevel() > 1 || menu.getTraderXp() > 0) {
			stopWith(minecraft, "librarian-reroll.bot.locked");
			return;
		}
		TradeTable table = PredictorState.tracker().table();
		LibrarianRoll roll = table == null ? null : OfferReader.read(menu.getOffers(), table);
		if (roll == null) {
			stopWith(minecraft, "librarian-reroll.bot.not_librarian");
			return;
		}
		if (freshRoll) {
			rerolls++;
		}
		lastRoll = roll;
		// Read the list now, so targets added or removed during the run count.
		List<Target> targets = TargetList.get();
		if (targets.isEmpty()) {
			pause(minecraft, Component.translatable("librarian-reroll.bot.paused_no_targets", LibrarianRerollClient.menuKey()), Component.translatable("librarian-reroll.pause.no_targets"));
			return;
		}
		LibrarianOffer match = null;
		for (Target target : targets) {
			match = roll.matching(target);
			if (match != null) {
				break;
			}
		}
		if (match != null) {
			phase = Phase.IDLE;
			minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.0F));
			player.sendSystemMessage(prefix().append(Component.translatable("librarian-reroll.bot.found",
					LibrarianRerollScreen.describeOffer(match), rerolls).withStyle(ChatFormatting.GREEN)));
			return;
		}
		if (rerolls >= LibrarianRerollConfig.get().maxRerolls) {
			player.closeContainer();
			stopWith(minecraft, "librarian-reroll.bot.max_rerolls", rerolls);
			return;
		}
		player.closeContainer();
		setPhase(Phase.BREAK);
		cooldown = actionDelay();
	}

	private static void breakLectern(Minecraft minecraft, LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode) {
		if (!isLectern(level)) {
			setPhase(Phase.WAIT_UNEMPLOYED);
			return;
		}
		if (phaseTicks > BREAK_TIMEOUT) {
			stopWith(minecraft, "librarian-reroll.bot.cant_break");
			return;
		}
		Inventory inventory = player.getInventory();
		BlockState state = level.getBlockState(lecternPos);
		int tool = bestToolSlot(inventory, state);
		if (tool >= 0) {
			inventory.setSelectedSlot(tool);
		} else {
			// Every axe left is worn out: stop before breaking one rather than fall back to bare hands.
			int worn = wornToolSlot(inventory, state);
			if (worn >= 0) {
				ItemStack stack = inventory.getItem(worn);
				pause(minecraft, Component.translatable("librarian-reroll.bot.paused_worn_tool", stack.getHoverName(), durabilityLeft(stack),
								LibrarianRerollClient.menuKey()),
						Component.translatable("librarian-reroll.pause.worn_tool"));
				return;
			}
		}
		player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(lecternPos));
		if (!gameMode.isDestroying()) {
			gameMode.startDestroyBlock(lecternPos, Direction.UP);
		} else {
			gameMode.continueDestroyBlock(lecternPos, Direction.UP);
		}
		player.swing(InteractionHand.MAIN_HAND, player.getItemInHand(InteractionHand.MAIN_HAND).getAttackAnimation(), false);
	}

	private static void waitUnemployed(Minecraft minecraft, ClientLevel level, Villager villager) {
		var profession = villager.getVillagerData().profession();
		if (profession.is(VillagerProfession.NONE)) {
			setPhase(Phase.PLACE);
			cooldown = actionDelay();
		} else if (isLectern(level)) {
			setPhase(Phase.BREAK);
		} else if (phaseTicks > UNEMPLOY_TIMEOUT) {
			stopWith(minecraft, "librarian-reroll.bot.kept_job");
		}
	}

	/** The roll that first matches any target, from the tracker's position, if it knows one. */
	public static LibrarianSequence.@Nullable Hit predictedHit() {
		Forecast.Start start = Forecast.start();
		if (start == null || start.preview()) {
			return null;
		}
		LibrarianSequence.Hit[] hits = Forecast.nextEach(start, TargetList.get());
		int soonest = Forecast.soonest(hits);
		return soonest < 0 ? null : hits[soonest];
	}

	private static int actionDelay() {
		return Math.max(0, LibrarianRerollConfig.get().actionDelayTicks);
	}

	private static boolean isLectern(ClientLevel level) {
		return level.getBlockState(lecternPos).is(Blocks.LECTERN);
	}

	/** Something solid next to the lectern to place it back against, preferring the block under it. */
	private static boolean findSupport(ClientLevel level) {
		for (Direction direction : new Direction[]{Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP}) {
			BlockPos neighbor = lecternPos.relative(direction);
			BlockState state = level.getBlockState(neighbor);
			if (!state.canBeReplaced() && !state.is(Blocks.LECTERN)) {
				againstPos = neighbor;
				againstFace = direction.getOpposite();
				return true;
			}
		}
		return false;
	}

	private static @Nullable Villager findVillager(ClientLevel level) {
		Vec3 center = Vec3.atCenterOf(lecternPos);
		Villager best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Villager villager : level.getEntitiesOfClass(Villager.class, new AABB(lecternPos).inflate(VILLAGER_RANGE))) {
			if (villager.isBaby()) {
				continue;
			}
			double distance = villager.distanceToSqr(center);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = villager;
			}
		}
		return best;
	}

	private static int findHotbar(Inventory inventory, net.minecraft.world.item.Item item) {
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			if (inventory.getItem(slot).is(item)) {
				return slot;
			}
		}
		return -1;
	}

	/**
	 * The hotbar slot that breaks {@code state} fastest without wearing a tool down to
	 * {@code minToolDurability}, or -1 if nothing usable beats a bare hand.
	 */
	private static int bestToolSlot(Inventory inventory, BlockState state) {
		int best = -1;
		float bestSpeed = 1.0F;
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			float speed = stack.getDestroySpeed(state);
			if (speed > bestSpeed && !isWorn(stack)) {
				bestSpeed = speed;
				best = slot;
			}
		}
		return best;
	}

	/** A hotbar tool that would beat a bare hand on {@code state} but is too worn to use, or -1. */
	private static int wornToolSlot(Inventory inventory, BlockState state) {
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.getDestroySpeed(state) > 1.0F && isWorn(stack)) {
				return slot;
			}
		}
		return -1;
	}

	private static boolean isWorn(ItemStack stack) {
		return stack.isDamageableItem() && durabilityLeft(stack) <= LibrarianRerollConfig.get().minToolDurability;
	}

	private static int durabilityLeft(ItemStack stack) {
		return stack.getMaxDamage() - stack.getDamageValue();
	}

	/** Swaps a stack of lecterns from the main inventory into the hotbar. Returns the hotbar slot, or -1. */
	private static int pullLecternIntoHotbar(Minecraft minecraft, LocalPlayer player) {
		Inventory inventory = player.getInventory();
		if (player.containerMenu != player.inventoryMenu || minecraft.gameMode == null) {
			return -1;
		}
		for (int slot = HOTBAR_SIZE; slot < Inventory.INVENTORY_SIZE; slot++) {
			if (inventory.getItem(slot).is(Items.LECTERN)) {
				int hotbar = lecternSlot >= 0 ? lecternSlot : inventory.getSelectedSlot();
				// Main inventory slots keep their index in the inventory menu.
				minecraft.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, player);
				lecternSlot = hotbar;
				return hotbar;
			}
		}
		return -1;
	}
}
