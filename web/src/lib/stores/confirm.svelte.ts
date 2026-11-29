export interface ConfirmRequest {
	title: string;
	message?: string;
	confirmLabel?: string;
	danger?: boolean;
}

/** Promise-based confirmation, rendered by <ConfirmHost/> in the app shell: `if (await confirm({...}))`. */
class ConfirmStore {
	current = $state<(ConfirmRequest & { resolve: (ok: boolean) => void }) | null>(null);

	ask(req: ConfirmRequest): Promise<boolean> {
		this.current?.resolve(false);
		return new Promise((resolve) => (this.current = { ...req, resolve }));
	}

	answer(ok: boolean) {
		this.current?.resolve(ok);
		this.current = null;
	}
}

export const confirmStore = new ConfirmStore();
export const confirm = (req: ConfirmRequest) => confirmStore.ask(req);
