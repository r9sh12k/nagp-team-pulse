<script lang="ts">
	interface Props {
		checked: boolean;
		label: string;
		hint?: string;
		disabled?: boolean;
		onchange?: (checked: boolean) => void;
	}

	let { checked = $bindable(), label, hint, disabled = false, onchange }: Props = $props();
	const uid = $props.id();
</script>

<div class="switch">
	<div class="text">
		<label for={uid}>{label}</label>
		{#if hint}<p>{hint}</p>{/if}
	</div>
	<button
		id={uid}
		type="button"
		role="switch"
		aria-label={label}
		aria-checked={checked}
		{disabled}
		onclick={() => {
			checked = !checked;
			onchange?.(checked);
		}}
	>
		<span></span>
	</button>
</div>

<style>
	.switch {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: var(--tp-space-4);
	}

	label {
		font-weight: 500;
		cursor: pointer;
	}

	p {
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
	}

	button {
		flex: none;
		position: relative;
		width: 36px;
		height: 20px;
		border: 0;
		border-radius: 999px;
		background: var(--tp-border-strong);
		transition: background-color var(--tp-duration) var(--tp-ease);
	}

	button span {
		position: absolute;
		top: 2px;
		left: 2px;
		width: 16px;
		height: 16px;
		border-radius: 50%;
		background: #fff;
		box-shadow: 0 1px 2px rgb(0 0 0 / 0.2);
		transition: transform var(--tp-duration) var(--tp-ease);
	}

	button[aria-checked='true'] {
		background: var(--tp-accent);
	}

	button[aria-checked='true'] span {
		transform: translateX(16px);
	}

	button:disabled {
		opacity: 0.5;
	}
</style>
