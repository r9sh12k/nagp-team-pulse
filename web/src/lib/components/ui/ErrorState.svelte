<script lang="ts">
	import { CircleAlert, RefreshCw } from '@lucide/svelte';
	import { ApiError, describeError } from '#lib/api/client.ts';
	import Button from './Button.svelte';

	let { error, onretry, compact = false }: { error: unknown; onretry?: () => void; compact?: boolean } = $props();

	const status = $derived(error instanceof ApiError ? error.status : 0);
	const title = $derived(
		status === 404 ? 'Not found' : status === 403 ? 'No access' : status >= 500 ? 'Service unavailable' : 'Couldn’t load'
	);
	const traceId = $derived(error instanceof ApiError ? error.problem.traceId : undefined);
</script>

<div class="err" class:compact role="alert">
	<CircleAlert size={compact ? 16 : 20} />
	<div class="text">
		<strong>{title}</strong>
		<span>{describeError(error)}</span>
		{#if traceId}<span class="trace mono">Ref {traceId}</span>{/if}
	</div>
	{#if onretry && status !== 404 && status !== 403}
		<Button size="sm" variant="ghost" onclick={onretry}><RefreshCw />Retry</Button>
	{/if}
</div>

<style>
	.err {
		display: flex;
		align-items: flex-start;
		gap: var(--tp-space-3);
		padding: var(--tp-space-4);
		border-radius: var(--tp-radius-lg);
		background: var(--tp-danger-soft);
		color: var(--tp-danger);
	}

	.compact {
		padding: var(--tp-space-3);
	}

	.text {
		flex: 1;
		display: grid;
		gap: 2px;
		font-size: var(--tp-text-sm);
	}

	strong {
		font-size: var(--tp-text-md);
	}

	span {
		color: var(--tp-text-2);
	}

	.trace {
		color: var(--tp-text-3);
		font-size: var(--tp-text-xs);
	}
</style>
