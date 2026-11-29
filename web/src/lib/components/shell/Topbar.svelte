<script lang="ts">
	import { Bell, LogOut, Menu as MenuIcon, Monitor, Moon, Plus, Search, Sun, UserRound } from '@lucide/svelte';
	import { goto } from '$app/navigation';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { inbox } from '#lib/stores/inbox.svelte.ts';
	import { theme, type ThemeChoice } from '#lib/stores/theme.svelte.ts';
	import Avatar from '../ui/Avatar.svelte';
	import Button from '../ui/Button.svelte';
	import Menu from '../ui/Menu.svelte';
	import Logo from './Logo.svelte';

	let { onmenu, onsearch }: { onmenu: () => void; onsearch: () => void } = $props();

	const isMac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform);
	const themes: { value: ThemeChoice; label: string; icon: typeof Sun }[] = [
		{ value: 'light', label: 'Light', icon: Sun },
		{ value: 'dark', label: 'Dark', icon: Moon },
		{ value: 'system', label: 'System', icon: Monitor }
	];
</script>

<header class="topbar">
	<button class="burger" aria-label="Open menu" onclick={onmenu}><MenuIcon size={20} /></button>
	<a class="mlogo" href="/" aria-label="TeamPulse home"><Logo wordmark={false} size={26} /></a>

	<button class="search" onclick={onsearch}>
		<Search size={15} />
		<span>Search or jump to…</span>
		<kbd>{isMac ? '⌘' : 'Ctrl'} K</kbd>
	</button>

	<div class="spacer"></div>

	<Button variant="primary" size="sm" onclick={() => activityLog.show()}>
		<Plus />
		<span class="hide-sm">Log activity</span>
	</Button>

	<a class="bell" href="/notifications" aria-label="Notifications{inbox.unread ? `, ${inbox.unread} unread` : ''}">
		<Bell size={18} />
		{#if inbox.unread > 0}<span class="dot num">{inbox.unread > 9 ? '9+' : inbox.unread}</span>{/if}
	</a>

	<Menu label="Account" width="232px">
		{#snippet trigger()}<Avatar name={session.profile?.displayName} size={32} />{/snippet}
		{#snippet children(close)}
			<div class="who">
				<strong>{session.profile?.displayName}</strong>
				<span>{session.profile?.email}</span>
			</div>
			<hr />
			<button role="menuitem" onclick={() => (close(), goto('/profile'))}><UserRound />Profile & settings</button>
			<div class="themes" role="group" aria-label="Theme">
				{#each themes as t (t.value)}
					<button
						class:on={theme.choice === t.value}
						aria-pressed={theme.choice === t.value}
						title={t.label}
						onclick={() => theme.set(t.value)}><t.icon size={15} /></button
					>
				{/each}
			</div>
			<hr />
			<button role="menuitem" onclick={() => session.signOut()}><LogOut />Sign out</button>
		{/snippet}
	</Menu>
</header>

<style>
	.topbar {
		position: sticky;
		top: 0;
		z-index: 20;
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		height: var(--tp-topbar);
		padding: 0 var(--tp-space-6);
		background: color-mix(in srgb, var(--tp-bg) 82%, transparent);
		backdrop-filter: saturate(1.6) blur(12px);
		border-bottom: 1px solid var(--tp-border);
	}

	.burger,
	.mlogo {
		display: none;
	}

	.burger {
		border: 0;
		background: transparent;
		padding: 6px;
		border-radius: var(--tp-radius-sm);
		color: var(--tp-text-2);
	}

	.search {
		display: flex;
		align-items: center;
		gap: 10px;
		width: min(380px, 40vw);
		height: 34px;
		padding: 0 8px 0 12px;
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-md);
		background: var(--tp-surface);
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
		text-align: left;
		transition: border-color var(--tp-duration-fast) var(--tp-ease);
	}

	.search:hover {
		border-color: var(--tp-border-strong);
	}

	.search span {
		flex: 1;
	}

	.spacer {
		flex: 1;
	}

	.bell {
		position: relative;
		display: grid;
		place-items: center;
		width: 36px;
		height: 36px;
		border-radius: var(--tp-radius-md);
		color: var(--tp-text-2);
	}

	.bell:hover {
		background: var(--tp-surface-2);
		color: var(--tp-text);
	}

	.dot {
		position: absolute;
		top: 3px;
		right: 2px;
		min-width: 17px;
		height: 17px;
		padding: 0 4px;
		border-radius: 999px;
		background: var(--tp-danger);
		color: #fff;
		font-size: 10px;
		font-weight: 700;
		line-height: 17px;
		text-align: center;
		box-shadow: 0 0 0 2px var(--tp-bg);
	}

	.who {
		display: grid;
		padding: 8px 10px 6px;
		line-height: 1.35;
	}

	.who strong {
		font-size: var(--tp-text-md);
	}

	.who span {
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.themes {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		gap: 2px;
		margin: 4px 6px;
		padding: 3px;
		border-radius: var(--tp-radius-md);
		background: var(--tp-surface-2);
	}

	.themes button {
		display: grid;
		place-items: center;
		height: 26px;
		border: 0;
		border-radius: 6px;
		background: transparent;
		color: var(--tp-text-3);
	}

	.themes button.on {
		background: var(--tp-surface);
		color: var(--tp-text);
		box-shadow: var(--tp-shadow-sm);
	}

	@media (max-width: 960px) {
		.topbar {
			padding: 0 var(--tp-space-4);
		}

		.burger,
		.mlogo {
			display: grid;
		}

		.search {
			width: 40px;
			padding: 0;
			justify-content: center;
		}

		.search span,
		.search kbd {
			display: none;
		}
	}

	@media (max-width: 520px) {
		.hide-sm {
			display: none;
		}
	}
</style>
