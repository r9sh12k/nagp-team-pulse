<script lang="ts">
	import { Compass } from '@lucide/svelte';
	import { page } from '$app/state';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
</script>

<svelte:head><title>Not found · TeamPulse</title></svelte:head>

<Card>
	<EmptyState icon={Compass} title={page.status === 404 ? 'This page doesn’t exist' : 'Something went wrong'} message={page.status === 404 ? undefined : page.error?.message}>
		<Button variant="primary" href="/">Back to Today</Button>
	</EmptyState>
</Card>
