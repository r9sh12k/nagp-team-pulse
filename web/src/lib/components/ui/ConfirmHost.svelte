<script lang="ts">
	import { confirmStore } from '#lib/stores/confirm.svelte.ts';
	import Button from './Button.svelte';
	import Dialog from './Dialog.svelte';

	let open = $state(false);
	$effect(() => {
		open = !!confirmStore.current;
	});
</script>

<Dialog bind:open title={confirmStore.current?.title ?? ''} size="sm" onclose={() => confirmStore.answer(false)}>
	{#if confirmStore.current?.message}<p class="muted">{confirmStore.current.message}</p>{/if}
	{#snippet footer()}
		<Button variant="ghost" onclick={() => confirmStore.answer(false)}>Cancel</Button>
		<Button variant={confirmStore.current?.danger ? 'danger' : 'primary'} onclick={() => confirmStore.answer(true)}>
			{confirmStore.current?.confirmLabel ?? 'Confirm'}
		</Button>
	{/snippet}
</Dialog>
