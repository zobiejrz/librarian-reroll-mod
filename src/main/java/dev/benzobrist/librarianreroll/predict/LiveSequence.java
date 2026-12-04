package dev.benzobrist.librarianreroll.predict;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.RandomSequences;

/**
 * Reads the Librarian sequence straight out of a server's saved random sequences. In singleplayer the
 * client can do this with the integrated server, which gives the exact current position without
 * having to observe any trades.
 */
public final class LiveSequence {
	private LiveSequence() {
	}

	/**
	 * @param current the state the next Librarian will roll from
	 * @param fresh   the state roll 0 rolls from, for counting how many rolls the world has used
	 */
	public record Snapshot(long worldSeed, TradeRng current, TradeRng fresh) {
	}

	/** Must run on the server thread. Empty if the saved data doesn't look the way this version writes it. */
	public static Optional<Snapshot> read(MinecraftServer server) {
		long worldSeed = server.overworld().getSeed();
		// RandomSequences keeps its settings private; its codec is the supported way to see them.
		Optional<JsonElement> encoded = RandomSequences.CODEC.encodeStart(JsonOps.INSTANCE, server.getRandomSequences()).result();
		if (encoded.isEmpty() || !encoded.get().isJsonObject()) {
			return Optional.empty();
		}
		JsonObject root = encoded.get().getAsJsonObject();
		int salt = root.has("salt") ? root.get("salt").getAsInt() : 0;
		boolean includeWorldSeed = !root.has("include_world_seed") || root.get("include_world_seed").getAsBoolean();
		boolean includeSequenceId = !root.has("include_sequence_id") || root.get("include_sequence_id").getAsBoolean();
		TradeRng fresh = TradeRng.forSequence(worldSeed, salt, includeWorldSeed, includeSequenceId, LibrarianSequence.SEQUENCE_ID);

		JsonObject sequences = root.has("sequences") ? root.getAsJsonObject("sequences") : new JsonObject();
		JsonElement sequence = sequences.get(LibrarianSequence.SEQUENCE_ID.toString());
		if (sequence == null) {
			// No villager has become a Librarian yet: the sequence is created on first use.
			return Optional.of(new Snapshot(worldSeed, fresh.copy(), fresh));
		}
		JsonElement source = sequence.isJsonObject() ? sequence.getAsJsonObject().get("source") : null;
		if (source == null || !source.isJsonArray() || source.getAsJsonArray().size() != 2) {
			return Optional.empty();
		}
		JsonArray longs = source.getAsJsonArray();
		return Optional.of(new Snapshot(worldSeed, new TradeRng(longs.get(0).getAsLong(), longs.get(1).getAsLong()), fresh));
	}
}
