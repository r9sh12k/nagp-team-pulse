/**
 * The global "Log activity" dialog and a change counter: pages read `activityLog.version` inside their
 * resources so progress, streaks and history refresh after a log or a retraction.
 */
class ActivityLog {
	open = $state(false);
	habitId = $state<string | null>(null);
	teamGoalId = $state<string | null>(null);
	version = $state(0);

	show(opts: { habitId?: string | null; teamGoalId?: string | null } = {}) {
		this.habitId = opts.habitId ?? null;
		this.teamGoalId = opts.teamGoalId ?? null;
		this.open = true;
	}

	/**
	 * Refreshes now (synchronous reads such as progress) and again shortly after: streaks, challenge points,
	 * badges and insights are computed by Lambdas from the event, a second or two later.
	 */
	changed() {
		this.version++;
		for (const ms of [2500, 6000]) setTimeout(() => this.version++, ms);
	}
}

export const activityLog = new ActivityLog();
