package io.github.rodbound;

import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;

/** A game test sequence that stops at its first failure, so the reported failure is the real one. */
final class Steps {
	private final GameTestSequence sequence;
	private final GameTestHelper helper;
	private boolean failed;

	Steps(GameTestHelper helper) {
		this.helper = helper;
		sequence = helper.startSequence();
	}

	Steps thenExecute(Runnable step) {
		sequence.thenExecute(() -> {
			if (failed) {
				return;
			}
			try {
				step.run();
			} catch (GameTestAssertException e) {
				failed = true;
				throw e;
			} catch (RuntimeException e) {
				failed = true;
				Rodbound.LOGGER.error("Test step threw", e);
				throw new GameTestAssertException(Component.literal(e.toString()), 0);
			}
		});
		return this;
	}

	Steps thenIdle(int ticks) {
		sequence.thenIdle(ticks);
		return this;
	}

	Steps thenWaitUntil(Runnable assertion) {
		sequence.thenWaitUntil(() -> {
			if (!failed) {
				assertion.run();
			}
		});
		return this;
	}

	void thenSucceed() {
		// Log the test's player out, so finished tests don't keep their chunks busy.
		sequence.thenExecute(() -> RodboundGameTest.Setup.finish(helper)).thenSucceed();
	}
}
