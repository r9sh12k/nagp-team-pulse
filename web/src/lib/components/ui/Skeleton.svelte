<script lang="ts">
	let {
		width = '100%',
		height = '14px',
		radius = '6px',
		count = 1,
		gap = '10px'
	}: { width?: string; height?: string; radius?: string; count?: number; gap?: string } = $props();
</script>

<div class="wrap" style:gap aria-hidden="true">
	{#each { length: count }, i (i)}
		<div class="sk" style:width={count > 1 && i === count - 1 ? '60%' : width} style:height style:border-radius={radius}></div>
	{/each}
</div>

<style>
	.wrap {
		display: grid;
	}

	.sk {
		background: linear-gradient(90deg, var(--tp-surface-2) 0%, var(--tp-surface-3) 50%, var(--tp-surface-2) 100%);
		background-size: 200% 100%;
		animation: shimmer 1.4s ease-in-out infinite;
	}

	@keyframes shimmer {
		from {
			background-position: 100% 0;
		}
		to {
			background-position: -100% 0;
		}
	}
</style>
