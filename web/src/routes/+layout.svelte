<script lang="ts">
	import '@fontsource-variable/inter';
	import '@fontsource-variable/jetbrains-mono';
	import '#lib/styles/global.css';

	import type { LayoutProps } from './$types';
	import { onMount } from 'svelte';
	import { afterNavigate } from '$app/navigation';
	import { session } from '#lib/auth/session.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { inbox } from '#lib/stores/inbox.svelte.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import { theme } from '#lib/stores/theme.svelte.ts';
	import CommandPalette from '#lib/components/shell/CommandPalette.svelte';
	import SignIn from '#lib/components/shell/SignIn.svelte';
	import Sidebar from '#lib/components/shell/Sidebar.svelte';
	import Topbar from '#lib/components/shell/Topbar.svelte';
	import LogActivityDialog from '#lib/components/LogActivityDialog.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import ConfirmHost from '#lib/components/ui/ConfirmHost.svelte';
	import Dialog from '#lib/components/ui/Dialog.svelte';
	import Spinner from '#lib/components/ui/Spinner.svelte';
	import Toaster from '#lib/components/ui/Toaster.svelte';

	let { children }: LayoutProps = $props();

	let menuOpen = $state(false);
	let paletteOpen = $state(false);
	let expired = $state(false);
	let main: HTMLElement | undefined = $state();

	onMount(() => {
		theme.init();
		session.load();
	});

	$effect(() => {
		if (session.status !== 'authenticated') return;
		catalog.ensure();
		org.ensure();
		inbox.start();
		return () => inbox.stop();
	});

	$effect(() => {
		expired = session.status === 'expired';
	});

	$effect(() => {
		if (session.status === 'anonymous') session.signIn();
	});

	afterNavigate(({ type }) => {
		// Move focus to the page for screen readers on client-side navigation
		if (type !== 'enter') main?.focus({ preventScroll: true });
	});

	function onkeydown(e: KeyboardEvent) {
		if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
			e.preventDefault();
			if (session.status === 'authenticated') paletteOpen = !paletteOpen;
		}
	}
</script>

<svelte:window {onkeydown} />

{#if session.status === 'loading'}
	<div class="boot" aria-busy="true"><Spinner size={22} /></div>
{:else if session.status === 'anonymous'}
	<!-- Not signed in: straight to identity-service's login page (via the BFF's OIDC flow), no extra screen -->
	<div class="boot" aria-busy="true"><Spinner size={22} /><span class="sr-only">Redirecting to sign in</span></div>
{:else if session.status === 'error'}
	<SignIn />
{:else}
	<a class="skip" href="#main">Skip to content</a>
	<Sidebar bind:open={menuOpen} />
	<div class="frame">
		<Topbar onmenu={() => (menuOpen = true)} onsearch={() => (paletteOpen = true)} />
		<main id="main" bind:this={main} tabindex="-1">
			{@render children()}
		</main>
	</div>
	<LogActivityDialog />
	<CommandPalette bind:open={paletteOpen} />
	<ConfirmHost />
	<Dialog bind:open={expired} title="Session expired" size="sm" onclose={() => session.signIn()}>
		<p class="muted">Sign in again to continue where you left off.</p>
		{#snippet footer()}
			<Button variant="primary" onclick={() => session.signIn()}>Sign in</Button>
		{/snippet}
	</Dialog>
{/if}
<Toaster />

<style>
	.boot {
		display: grid;
		place-items: center;
		min-height: 100dvh;
		color: var(--tp-accent);
	}

	.frame {
		margin-left: var(--tp-sidebar);
		min-height: 100dvh;
		display: flex;
		flex-direction: column;
	}

	main {
		flex: 1;
		width: 100%;
		max-width: var(--tp-content-max);
		margin: 0 auto;
		padding: var(--tp-space-8) var(--tp-space-8) var(--tp-space-12);
		outline: none;
	}

	.skip {
		position: absolute;
		left: -9999px;
		top: 8px;
		z-index: 100;
		padding: 8px 12px;
		border-radius: var(--tp-radius-md);
		background: var(--tp-accent);
		color: var(--tp-accent-fg);
	}

	.skip:focus {
		left: 8px;
	}

	@media (max-width: 960px) {
		.frame {
			margin-left: 0;
		}

		main {
			padding: var(--tp-space-6) var(--tp-space-4) var(--tp-space-10);
		}
	}
</style>
