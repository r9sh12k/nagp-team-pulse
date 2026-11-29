<script lang="ts">
	let { size = 28, wordmark = true }: { size?: number; wordmark?: boolean } = $props();
</script>

<span class="logo">
	<svg width={size} height={size} viewBox="0 0 32 32" aria-hidden="true">
		<rect width="32" height="32" rx="9" fill="var(--tp-accent)" />
		<path
			d="M6 17h5l2.5-6 4 11 3-8 1.5 3H26"
			fill="none"
			stroke="var(--tp-accent-fg)"
			stroke-width="2.4"
			stroke-linecap="round"
			stroke-linejoin="round"
		/>
	</svg>
	{#if wordmark}<span class="word">TeamPulse</span>{/if}
</span>

<style>
	.logo {
		display: inline-flex;
		align-items: center;
		gap: 10px;
	}

	.word {
		font-weight: 650;
		font-size: 15px;
		letter-spacing: -0.02em;
	}
</style>
