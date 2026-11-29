<script lang="ts">
	import { ArrowRight, ShieldCheck } from '@lucide/svelte';
	import Button from '../ui/Button.svelte';
	import Logo from './Logo.svelte';

	// Shown only when the BFF can't be reached; signed-out visitors go straight to the login page.
	let busy = $state(false);
</script>

<svelte:head><title>Unavailable · TeamPulse</title></svelte:head>

<main class="signin">
	<section class="art" aria-hidden="true">
		<svg viewBox="0 0 600 600" preserveAspectRatio="xMidYMid slice">
			<defs>
				<radialGradient id="g" cx="30%" cy="30%" r="80%">
					<stop offset="0" stop-color="#2dd4bf" stop-opacity="0.55" />
					<stop offset="1" stop-color="#0f766e" stop-opacity="0" />
				</radialGradient>
			</defs>
			<rect width="600" height="600" fill="url(#g)" />
			{#each [0, 1, 2, 3, 4] as i (i)}
				<circle cx="300" cy="300" r={90 + i * 62} fill="none" stroke="#fff" stroke-opacity={0.13 - i * 0.02} stroke-width="1.5" />
			{/each}
			<path
				class="pulse"
				d="M40 300h150l30-70 50 150 40-120 22 40h228"
				fill="none"
				stroke="#fff"
				stroke-width="4"
				stroke-linecap="round"
				stroke-linejoin="round"
			/>
		</svg>
		<div class="art-logo"><Logo size={32} /></div>
	</section>

	<section class="panel">
		<div class="card">
			<div class="mlogo"><Logo size={32} /></div>
			<h1>TeamPulse is unavailable</h1>
			<p class="muted">We couldn’t reach the service. Check your connection and try again.</p>
			<Button
				variant="primary"
				size="lg"
				block
				loading={busy}
				onclick={() => {
					busy = true;
					location.reload();
				}}
			>
				Try again
				<ArrowRight />
			</Button>
			<p class="foot"><ShieldCheck size={14} /> Your personal data is visible only to you.</p>
		</div>
	</section>
</main>

<style>
	.signin {
		display: grid;
		grid-template-columns: 1.1fr 1fr;
		min-height: 100dvh;
	}

	.art {
		position: relative;
		overflow: hidden;
		background: linear-gradient(150deg, #0b4f4a 0%, #0f766e 55%, #115e59 100%);
	}

	.art svg {
		position: absolute;
		inset: 0;
		width: 100%;
		height: 100%;
	}

	.pulse {
		stroke-dasharray: 900;
		stroke-dashoffset: 900;
		animation: draw 2.4s var(--tp-ease) 0.2s forwards;
	}

	.art-logo {
		position: absolute;
		left: 40px;
		top: 36px;
		--tp-accent: #fff;
		--tp-accent-fg: #0f766e;
		color: #fff;
	}

	.panel {
		display: grid;
		place-items: center;
		padding: var(--tp-space-8);
	}

	.card {
		width: min(380px, 100%);
		display: grid;
		gap: var(--tp-space-4);
	}

	.mlogo {
		display: none;
		margin-bottom: var(--tp-space-6);
	}

	h1 {
		font-size: var(--tp-text-3xl);
		letter-spacing: -0.03em;
	}

	.muted {
		margin-top: -8px;
		margin-bottom: var(--tp-space-4);
		font-size: var(--tp-text-lg);
	}


	.foot {
		display: flex;
		align-items: center;
		gap: 6px;
		margin-top: var(--tp-space-2);
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
	}

	@keyframes draw {
		to {
			stroke-dashoffset: 0;
		}
	}

	@media (max-width: 860px) {
		.signin {
			grid-template-columns: 1fr;
		}

		.art {
			display: none;
		}

		.mlogo {
			display: block;
		}
	}
</style>
