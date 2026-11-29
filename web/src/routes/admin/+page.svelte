<script lang="ts">
	import { goto } from '$app/navigation';
	import { session } from '#lib/auth/session.svelte.ts';
	import { allowed, NAV } from '#lib/nav.ts';
	import Guard from '#lib/components/Guard.svelte';

	const first = $derived(
		NAV.flatMap((s) => s.items).find((i) => i.href.startsWith('/admin/') && allowed(i, (p) => session.can(p)))
	);

	$effect(() => {
		if (first) goto(first.href, { replace: true });
	});
</script>

{#if !first}
	<Guard permission="ORG_MANAGE">{''}</Guard>
{/if}
