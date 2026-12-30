package dev.masterlxz.oficina.checkpoint;

import java.util.Optional;

/**
 * Result of going back to an older checkpoint or switching the current timeline.
 *
 * @param target            chosen checkpoint (the new top of the current timeline)
 * @param alreadyAtTarget   true if the world already matched the chosen checkpoint
 * @param savedTimelineName name of the side timeline that preserved the previous current timeline, if any
 */
public record RestoreResult(
		Checkpoint target,
		boolean alreadyAtTarget,
		Optional<String> savedTimelineName) {
}
