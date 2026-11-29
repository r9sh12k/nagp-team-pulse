import { notifications } from '#lib/api/endpoints.ts';

const POLL_MS = 60_000;

/** Unread notification badge: polls while the tab is visible, refreshes when it becomes visible again. */
class InboxBadge {
	unread = $state(0);
	#timer: ReturnType<typeof setInterval> | null = null;

	start() {
		if (this.#timer) return;
		this.refresh();
		this.#timer = setInterval(() => document.visibilityState === 'visible' && this.refresh(), POLL_MS);
		document.addEventListener('visibilitychange', this.#onVisible);
	}

	stop() {
		if (this.#timer) clearInterval(this.#timer);
		this.#timer = null;
		document.removeEventListener('visibilitychange', this.#onVisible);
	}

	#onVisible = () => {
		if (document.visibilityState === 'visible') this.refresh();
	};

	async refresh() {
		try {
			this.unread = (await notifications.inbox({ unread: true, limit: 1 })).unreadCount;
		} catch {
			// The bell simply keeps its last value when notification-service is unavailable
		}
	}
}

export const inbox = new InboxBadge();
