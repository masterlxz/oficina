package dev.masterlxz.oficina.checkpoint;

import java.util.Optional;

/**
 * Result of going back the world to an older checkpoint.
 *
 * @param target           chosen checkpoint
 * @param backupHash       hash of the safety checkpoint created before (empty if nothing changed)
 * @param restoreHash      hash of the new checkpoint that records the restore (empty if the world already matched it)
 * @param alreadyAtTarget  true if the world already had the content of the chosen checkpoint
 * @param backupName       name used for the safety checkpoint (exists even when backupHash is empty)
 */
public record RestoreResult(
		Checkpoint target,
		Optional<String> backupHash,
		Optional<String> restoreHash,
		boolean alreadyAtTarget,
		String backupName) {
}
