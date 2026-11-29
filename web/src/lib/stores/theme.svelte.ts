export type ThemeChoice = 'system' | 'light' | 'dark';

const KEY = 'tp.theme';

/** Light/dark theme: the user's choice wins, otherwise the OS setting; always stamped on <html data-theme>. */
class Theme {
	choice = $state<ThemeChoice>('system');
	#systemDark = $state(false);
	resolved = $derived<'light' | 'dark'>(
		this.choice === 'system' ? (this.#systemDark ? 'dark' : 'light') : this.choice
	);

	init() {
		const stored = localStorage.getItem(KEY);
		if (stored === 'light' || stored === 'dark' || stored === 'system') this.choice = stored;
		const mq = matchMedia('(prefers-color-scheme: dark)');
		this.#systemDark = mq.matches;
		mq.addEventListener('change', (e) => (this.#systemDark = e.matches));
		$effect.root(() => {
			$effect(() => {
				document.documentElement.dataset.theme = this.resolved;
			});
		});
	}

	set(choice: ThemeChoice) {
		this.choice = choice;
		localStorage.setItem(KEY, choice);
	}

	toggle() {
		this.set(this.resolved === 'dark' ? 'light' : 'dark');
	}
}

export const theme = new Theme();
