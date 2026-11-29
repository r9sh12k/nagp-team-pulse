<script lang="ts">
	import { initials } from '#lib/utils/format.ts';

	let { name, size = 32 }: { name: string | null | undefined; size?: number } = $props();

	// Stable hue per name, so a person keeps their colour everywhere
	const hue = $derived([...(name ?? '')].reduce((h, c) => (h * 31 + c.charCodeAt(0)) % 360, 7));
</script>

<span
	class="avatar"
	style:width="{size}px"
	style:height="{size}px"
	style:font-size="{Math.round(size * 0.38)}px"
	style:--h={hue}
	aria-hidden="true">{initials(name)}</span
>

<style>
	.avatar {
		display: inline-grid;
		place-items: center;
		flex: none;
		border-radius: 50%;
		font-weight: 600;
		letter-spacing: 0.02em;
		color: hsl(var(--h) 45% 28%);
		background: hsl(var(--h) 55% 88%);
	}

	:global([data-theme='dark']) .avatar {
		color: hsl(var(--h) 60% 82%);
		background: hsl(var(--h) 30% 24%);
	}
</style>
