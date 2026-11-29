<script lang="ts">
	import type { Snippet } from 'svelte';
	import { Lock } from '@lucide/svelte';
	import type { Permission } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import Card from './ui/Card.svelte';
	import EmptyState from './ui/EmptyState.svelte';

	/** Renders children only for users holding the permission somewhere; the API enforces it regardless. */
	let { permission, children }: { permission: Permission; children: Snippet } = $props();
</script>

{#if session.can(permission)}
	{@render children()}
{:else}
	<Card>
		<EmptyState icon={Lock} title="This area isn’t available to you">
			<a class="link" href="/">Back to Today</a>
		</EmptyState>
	</Card>
{/if}
