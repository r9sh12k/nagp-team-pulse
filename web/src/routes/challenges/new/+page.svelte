<script lang="ts">
	import { Lock } from '@lucide/svelte';
	import { goto } from '$app/navigation';
	import { challenges } from '#lib/api/endpoints.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import ChallengeForm from '#lib/components/ChallengeForm.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
</script>

<div class="stack">
	<PageHeader title="New challenge" back={{ href: '/challenges', label: 'Challenges' }} />
	{#if session.can('CHALLENGE_MANAGE')}
		<ChallengeForm
			submitLabel="Save draft"
			oncancel={() => goto('/challenges')}
			onsubmit={async (body) => {
				const created = await challenges.create(body);
				toast.success('Draft saved. Publish it when ready.');
				goto(`/challenges/${created.id}`);
			}}
		/>
	{:else}
		<Card><EmptyState icon={Lock} title="Only team leads and managers create challenges" /></Card>
	{/if}
</div>
