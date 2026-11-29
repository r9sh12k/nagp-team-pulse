import { describeError } from '#lib/api/client.ts';

export type ToastKind = 'success' | 'error' | 'info';

export interface Toast {
	id: number;
	kind: ToastKind;
	message: string;
	action?: { label: string; run: () => void };
}

class Toasts {
	items = $state<Toast[]>([]);
	#next = 1;

	push(kind: ToastKind, message: string, action?: Toast['action'], ttl = kind === 'error' ? 6000 : 3500) {
		const id = this.#next++;
		this.items = [...this.items.slice(-3), { id, kind, message, action }];
		setTimeout(() => this.dismiss(id), ttl);
		return id;
	}

	success(message: string, action?: Toast['action']) {
		return this.push('success', message, action);
	}

	info(message: string) {
		return this.push('info', message);
	}

	error(err: unknown) {
		return this.push('error', typeof err === 'string' ? err : describeError(err));
	}

	dismiss(id: number) {
		this.items = this.items.filter((t) => t.id !== id);
	}
}

export const toast = new Toasts();
