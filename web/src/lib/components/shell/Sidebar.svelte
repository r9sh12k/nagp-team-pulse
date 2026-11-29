<script lang="ts">
	import { page } from '$app/state';
	import { session } from '#lib/auth/session.svelte.ts';
	import { allowed, isActive, NAV } from '#lib/nav.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import Avatar from '../ui/Avatar.svelte';
	import Logo from './Logo.svelte';

	let { open = $bindable(false) }: { open?: boolean } = $props();

	const sections = $derived(
		NAV.map((s) => ({ ...s, items: s.items.filter((i) => allowed(i, (p) => session.can(p))) })).filter(
			(s) => s.items.length > 0
		)
	);
	const home = $derived(org.nameOfPath(session.profile?.homePath));
</script>

<aside class="sidebar" class:open aria-label="Main">
	<a class="brand" href="/" onclick={() => (open = false)}><Logo /></a>

	<nav>
		{#each sections as section (section.label ?? 'main')}
			<div class="section">
				{#if section.label}<div class="label">{section.label}</div>{/if}
				<ul>
					{#each section.items as item (item.href)}
						{@const active = isActive(item.href, page.url.pathname)}
						<li>
							<a href={item.href} aria-current={active ? 'page' : undefined} onclick={() => (open = false)}>
								<item.icon size={17} strokeWidth={active ? 2.2 : 1.8} />
								<span>{item.label}</span>
							</a>
						</li>
					{/each}
				</ul>
			</div>
		{/each}
	</nav>

	<a class="me" href="/profile" onclick={() => (open = false)} aria-current={page.url.pathname === '/profile' ? 'page' : undefined}>
		<Avatar name={session.profile?.displayName} size={30} />
		<span class="who">
			<strong>{session.profile?.displayName}</strong>
			{#if home}<span>{home}</span>{/if}
		</span>
	</a>
</aside>
{#if open}
	<button class="scrim" aria-label="Close menu" onclick={() => (open = false)}></button>
{/if}

<style>
	.sidebar {
		position: fixed;
		inset: 0 auto 0 0;
		z-index: 30;
		width: var(--tp-sidebar);
		display: flex;
		flex-direction: column;
		padding: var(--tp-space-4) var(--tp-space-3);
		background: var(--tp-bg);
		border-right: 1px solid var(--tp-border);
	}

	.brand {
		padding: 6px 10px 18px;
	}

	nav {
		flex: 1;
		overflow-y: auto;
		display: grid;
		align-content: start;
		gap: var(--tp-space-5);
	}

	.label {
		padding: 0 12px 6px;
		font-size: 11px;
		font-weight: 600;
		text-transform: uppercase;
		letter-spacing: 0.06em;
		color: var(--tp-text-3);
	}

	ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		gap: 2px;
	}

	nav a {
		display: flex;
		align-items: center;
		gap: 12px;
		height: 36px;
		padding: 0 12px;
		border-radius: var(--tp-radius-md);
		color: var(--tp-text-2);
		font-weight: 500;
		transition:
			background-color var(--tp-duration-fast) var(--tp-ease),
			color var(--tp-duration-fast) var(--tp-ease);
	}

	nav a:hover {
		background: var(--tp-surface-2);
		color: var(--tp-text);
	}

	nav a[aria-current='page'] {
		background: var(--tp-surface);
		color: var(--tp-text);
		box-shadow:
			var(--tp-shadow-sm),
			inset 0 0 0 1px var(--tp-border);
	}

	nav a[aria-current='page'] :global(svg) {
		color: var(--tp-accent);
	}

	.me {
		display: flex;
		align-items: center;
		gap: 10px;
		margin-top: var(--tp-space-3);
		padding: 8px 10px;
		border-radius: var(--tp-radius-md);
	}

	.me:hover,
	.me[aria-current='page'] {
		background: var(--tp-surface-2);
	}

	.who {
		display: grid;
		min-width: 0;
		line-height: 1.3;
	}

	.who strong {
		font-size: var(--tp-text-sm);
		font-weight: 600;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.who span {
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.scrim {
		display: none;
	}

	@media (max-width: 960px) {
		.sidebar {
			transform: translateX(-100%);
			transition: transform var(--tp-duration-slow) var(--tp-ease);
			box-shadow: var(--tp-shadow-lg);
			background: var(--tp-surface);
		}

		.sidebar.open {
			transform: none;
		}

		.scrim {
			display: block;
			position: fixed;
			inset: 0;
			z-index: 29;
			border: 0;
			background: var(--tp-overlay);
		}
	}
</style>
