<script lang="ts">
	import type { Component } from 'svelte';
	import { CornerDownLeft, Moon, Plus, Search, Trophy } from '@lucide/svelte';
	import { goto } from '$app/navigation';
	import { session } from '#lib/auth/session.svelte.ts';
	import { allowed, NAV, SECONDARY } from '#lib/nav.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { theme } from '#lib/stores/theme.svelte.ts';

	let { open = $bindable(false) }: { open?: boolean } = $props();

	interface Command {
		id: string;
		label: string;
		group: string;
		icon: Component<{ size?: number }>;
		keywords?: string;
		run: () => void;
	}

	let query = $state('');
	let index = $state(0);
	let el: HTMLDialogElement | undefined = $state();
	let input: HTMLInputElement | undefined = $state();

	const commands = $derived.by<Command[]>(() => {
		const can = (p: Parameters<typeof session.can>[0]) => session.can(p);
		const nav = [...NAV.flatMap((s) => s.items), ...SECONDARY]
			.filter((i) => allowed(i, can))
			.map((i) => ({
				id: i.href,
				label: i.label,
				group: 'Go to',
				icon: i.icon,
				keywords: i.keywords,
				run: () => goto(i.href)
			}));
		const actions: Command[] = [
			{ id: 'log', label: 'Log activity', group: 'Actions', icon: Plus, keywords: 'track add', run: () => activityLog.show() },
			{ id: 'habit', label: 'New habit', group: 'Actions', icon: Plus, keywords: 'create goal', run: () => goto('/habits?new=1') }
		];
		if (session.can('CHALLENGE_MANAGE'))
			actions.push({ id: 'challenge', label: 'New challenge', group: 'Actions', icon: Trophy, run: () => goto('/challenges/new') });
		actions.push({ id: 'theme', label: 'Toggle dark mode', group: 'Actions', icon: Moon, keywords: 'theme light', run: () => theme.toggle() });
		return [...actions, ...nav];
	});

	const results = $derived.by(() => {
		const q = query.trim().toLowerCase();
		if (!q) return commands;
		return commands
			.map((c) => {
				const hay = `${c.label} ${c.keywords ?? ''}`.toLowerCase();
				const score = c.label.toLowerCase().startsWith(q) ? 0 : hay.includes(q) ? 1 : -1;
				return { c, score };
			})
			.filter((r) => r.score >= 0)
			.sort((a, b) => a.score - b.score)
			.map((r) => r.c);
	});

	const groups = $derived([...new Set(results.map((r) => r.group))]);

	$effect(() => {
		if (!el) return;
		if (open && !el.open) {
			query = '';
			index = 0;
			el.showModal();
			queueMicrotask(() => input?.focus());
		} else if (!open && el.open) el.close();
	});

	$effect(() => {
		void query;
		index = 0;
	});

	function run(c: Command) {
		open = false;
		c.run();
	}

	function onkeydown(e: KeyboardEvent) {
		if (e.key === 'ArrowDown') index = Math.min(results.length - 1, index + 1);
		else if (e.key === 'ArrowUp') index = Math.max(0, index - 1);
		else if (e.key === 'Enter' && results[index]) run(results[index]);
		else return;
		e.preventDefault();
		el?.querySelector(`[data-i="${index}"]`)?.scrollIntoView({ block: 'nearest' });
	}
</script>

<dialog bind:this={el} class="cp" aria-label="Command menu" onclose={() => (open = false)} onclick={(e) => e.target === el && (open = false)}>
	<div class="box">
		<label class="q">
			<Search size={17} />
			<input
				bind:this={input}
				bind:value={query}
				{onkeydown}
				placeholder="Search pages and actions"
				aria-label="Search pages and actions"
				role="combobox"
				aria-expanded="true"
				aria-controls="cp-list"
				aria-activedescendant={results[index] ? `cp-${results[index].id}` : undefined}
			/>
			<kbd>Esc</kbd>
		</label>
		<div class="list" id="cp-list" role="listbox">
			{#each groups as g (g)}
				<div class="group" role="presentation">{g}</div>
				{#each results as c, i (c.id)}
					{#if c.group === g}
						<button
							id="cp-{c.id}"
							type="button"
							role="option"
							aria-selected={i === index}
							data-i={i}
							class:active={i === index}
							onmousemove={() => (index = i)}
							onclick={() => run(c)}
						>
							<c.icon size={16} />
							<span>{c.label}</span>
							{#if i === index}<CornerDownLeft size={14} />{/if}
						</button>
					{/if}
				{/each}
			{:else}
				<p class="none">No results</p>
			{/each}
		</div>
	</div>
</dialog>

<style>
	.cp {
		margin: 12vh auto auto;
		padding: 0;
		width: min(560px, calc(100vw - 32px));
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-xl);
		background: var(--tp-surface);
		color: var(--tp-text);
		box-shadow: var(--tp-shadow-lg);
	}

	.cp[open] {
		animation: pop var(--tp-duration) var(--tp-ease);
	}

	.cp::backdrop {
		background: var(--tp-overlay);
		backdrop-filter: blur(2px);
	}

	.q {
		display: flex;
		align-items: center;
		gap: 12px;
		padding: 0 16px;
		height: 54px;
		border-bottom: 1px solid var(--tp-border);
		color: var(--tp-text-3);
	}

	input {
		flex: 1;
		border: 0;
		outline: none;
		background: transparent;
		font-size: var(--tp-text-lg);
		color: var(--tp-text);
	}

	.list {
		max-height: 360px;
		overflow-y: auto;
		padding: 6px;
	}

	.group {
		padding: 10px 10px 4px;
		font-size: 11px;
		font-weight: 600;
		text-transform: uppercase;
		letter-spacing: 0.06em;
		color: var(--tp-text-3);
	}

	button {
		display: flex;
		align-items: center;
		gap: 12px;
		width: 100%;
		height: 40px;
		padding: 0 10px;
		border: 0;
		border-radius: var(--tp-radius-md);
		background: transparent;
		text-align: left;
		color: var(--tp-text-2);
	}

	button span {
		flex: 1;
		color: var(--tp-text);
	}

	button.active {
		background: var(--tp-surface-2);
	}

	.none {
		padding: 24px;
		text-align: center;
		color: var(--tp-text-3);
	}

	@keyframes pop {
		from {
			opacity: 0;
			transform: scale(0.98);
		}
	}
</style>
