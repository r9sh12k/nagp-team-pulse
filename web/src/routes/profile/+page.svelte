<script lang="ts">
	import { Award, Globe, Mail, MapPin } from '@lucide/svelte';
	import { ApiError } from '#lib/api/client.ts';
	import { challenges, identity, notifications } from '#lib/api/endpoints.ts';
	import type { NotificationPreferences, NotificationType } from '#lib/api/types.ts';
	import { ROLE_LABELS } from '#lib/auth/grants.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import { theme, type ThemeChoice } from '#lib/stores/theme.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { date } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import Avatar from '#lib/components/ui/Avatar.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import Field from '#lib/components/ui/Field.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import Switch from '#lib/components/ui/Switch.svelte';

	const TYPES: { value: NotificationType; label: string }[] = [
		{ value: 'REMINDER', label: 'Habit reminders' },
		{ value: 'STREAK_MILESTONE', label: 'Streak milestones' },
		{ value: 'BADGE_AWARDED', label: 'Badges' },
		{ value: 'CHALLENGE_PUBLISHED', label: 'New challenges' },
		{ value: 'CHALLENGE_PROGRESS', label: 'Challenge progress' },
		{ value: 'CHALLENGE_COMPLETED', label: 'Challenge results' }
	];

	const p = $derived(session.profile);
	const badges = resource((signal) => challenges.myBadges({ signal }));
	const prefsRes = resource((signal) => notifications.preferences({ signal }));

	let prefs = $state<NotificationPreferences | null>(null);
	let quiet = $state(false);
	let saving = $state(false);
	$effect(() => {
		const d = prefsRes.data;
		if (d) {
			prefs = { ...d, emailOptOuts: [...(d.emailOptOuts ?? [])] };
			quiet = !!(d.quietStart && d.quietEnd);
		}
	});

	let quietError = $state<string | null>(null);

	async function save() {
		if (!prefs || saving) return;
		const start = prefs.quietStart?.slice(0, 5) ?? '22:00';
		const end = prefs.quietEnd?.slice(0, 5) ?? '07:00';
		quietError = quiet && start === end ? 'Start and end must differ' : null;
		if (quietError) return;
		saving = true;
		try {
			const body: NotificationPreferences = {
				...prefs,
				quietStart: quiet ? (prefs.quietStart?.slice(0, 5) ?? '22:00') : null,
				quietEnd: quiet ? (prefs.quietEnd?.slice(0, 5) ?? '07:00') : null
			};
			prefsRes.set(await notifications.savePreferences(body));
			toast.success('Preferences saved');
		} catch (err) {
			toast.error(err);
		} finally {
			saving = false;
		}
	}

	function toggleOptOut(t: NotificationType, enabled: boolean) {
		if (!prefs) return;
		prefs.emailOptOuts = enabled ? prefs.emailOptOuts.filter((x) => x !== t) : [...prefs.emailOptOuts, t];
	}

	// Password change (the API checks the current password and the policy; we pre-check the obvious)
	let pw = $state({ current: '', next: '', repeat: '' });
	let pwErrors = $state<Record<string, string>>({});
	let pwSaving = $state(false);

	async function changePassword(e: SubmitEvent) {
		e.preventDefault();
		if (pwSaving) return;
		const errs: Record<string, string> = {};
		if (!pw.current) errs.currentPassword = 'Enter your current password';
		if (pw.next.length < 10) errs.newPassword = 'Use at least 10 characters';
		else if (!/[A-Za-z]/.test(pw.next) || !/\d/.test(pw.next)) errs.newPassword = 'Include a letter and a digit';
		if (pw.next !== pw.repeat) errs.repeat = 'The passwords don’t match';
		pwErrors = errs;
		if (Object.keys(errs).length) return;
		pwSaving = true;
		try {
			await identity.changePassword(pw.current, pw.next);
			pw = { current: '', next: '', repeat: '' };
			toast.success('Password changed');
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) pwErrors = err.fieldErrors;
			else toast.error(err);
		} finally {
			pwSaving = false;
		}
	}

	const themes: { value: ThemeChoice; label: string }[] = [
		{ value: 'light', label: 'Light' },
		{ value: 'dark', label: 'Dark' },
		{ value: 'system', label: 'System' }
	];
</script>

<div class="stack narrow">
	<PageHeader title="Profile" />

	<Card>
		<div class="me">
			<Avatar name={p?.displayName} size={64} />
			<div class="who">
				<h2>{p?.displayName}</h2>
				<div class="facts">
					<span><Mail size={14} />{p?.email}</span>
					{#if p?.homePath}<span><MapPin size={14} />{org.trail(p.homePath).slice(1).join(' / ') || org.nameOfPath(p.homePath)}</span>{/if}
					<span><Globe size={14} />{p?.timezone}</span>
				</div>
				{#if session.grants.length}
					<div class="roles">
						{#each session.grants as g (g.role + g.path)}
							<Pill tone="accent">{ROLE_LABELS[g.role]} · {org.nameOfPath(g.path)}</Pill>
						{/each}
					</div>
				{/if}
			</div>
		</div>
	</Card>

	<Card title="Badges">
		{#if badges.error}
			<ErrorState compact error={badges.error} onretry={badges.reload} />
		{:else if badges.loading}
			<Skeleton height="72px" />
		{:else if !badges.data?.length}
			<EmptyState compact icon={Award} title="No badges yet" message="Keep a streak going or finish a challenge." />
		{:else}
			<ul class="badges">
				{#each badges.data as b (b.code)}
					<li>
						<span class="medal"><Award size={22} /></span>
						<strong>{b.name}</strong>
						<span class="subtle">{date(b.awardedAt, true)}</span>
					</li>
				{/each}
			</ul>
		{/if}
	</Card>

	<Card title="Appearance">
		<div class="row">
			<span class="muted grow">Theme</span>
			<Segmented label="Theme" value={theme.choice} onchange={(v) => theme.set(v)} options={themes} />
		</div>
	</Card>

	<Card title="Password">
		<form class="form pw" onsubmit={changePassword} novalidate>
			<Field label="Current password" for="pw-current" error={pwErrors.currentPassword}>
				<input id="pw-current" class="input" type="password" autocomplete="current-password" bind:value={pw.current} aria-invalid={!!pwErrors.currentPassword} />
			</Field>
			<div class="form-row">
				<Field label="New password" for="pw-new" hint="At least 10 characters, with a letter and a digit." error={pwErrors.newPassword}>
					<input id="pw-new" class="input" type="password" autocomplete="new-password" bind:value={pw.next} aria-invalid={!!pwErrors.newPassword} />
				</Field>
				<Field label="Repeat new password" for="pw-repeat" error={pwErrors.repeat}>
					<input id="pw-repeat" class="input" type="password" autocomplete="new-password" bind:value={pw.repeat} aria-invalid={!!pwErrors.repeat} />
				</Field>
			</div>
			<div class="save"><Button variant="primary" type="submit" loading={pwSaving}>Change password</Button></div>
		</form>
	</Card>

	<section id="notifications">
		<Card title="Notifications">
			{#if prefsRes.error}
				<ErrorState compact error={prefsRes.error} onretry={prefsRes.reload} />
			{:else if !prefs}
				<Skeleton count={4} height="28px" />
			{:else}
				<div class="prefs">
					<Switch bind:checked={prefs.emailEnabled} label="Email" hint="In-app notifications are always on." />
					{#if prefs.emailEnabled}
						<div class="sub">
							{#each TYPES as t (t.value)}
								<Switch
									checked={!prefs.emailOptOuts.includes(t.value)}
									label={t.label}
									onchange={(on) => toggleOptOut(t.value, on)}
								/>
							{/each}
						</div>
					{/if}
					<Switch bind:checked={quiet} label="Quiet hours" hint="Hold reminders overnight." />
					{#if quiet}
						<div class="form-row sub">
							<Field label="From" for="q-start">
								<input id="q-start" class="input" type="time" value={prefs.quietStart?.slice(0, 5) ?? '22:00'} oninput={(e) => prefs && (prefs.quietStart = e.currentTarget.value)} />
							</Field>
							<Field label="To" for="q-end" error={quietError}>
								<input id="q-end" class="input" type="time" value={prefs.quietEnd?.slice(0, 5) ?? '07:00'} oninput={(e) => prefs && (prefs.quietEnd = e.currentTarget.value)} />
							</Field>
						</div>
					{/if}
					<div class="save"><Button variant="primary" loading={saving} onclick={save}>Save</Button></div>
				</div>
			{/if}
		</Card>
	</section>
</div>

<style>
	.narrow {
		max-width: 760px;
	}

	.me {
		display: flex;
		gap: var(--tp-space-5);
		align-items: flex-start;
	}

	.who {
		display: grid;
		gap: var(--tp-space-2);
		min-width: 0;
	}

	.who h2 {
		font-size: var(--tp-text-xl);
	}

	.facts {
		display: flex;
		flex-wrap: wrap;
		gap: var(--tp-space-2) var(--tp-space-5);
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
	}

	.facts span {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}

	.facts :global(svg) {
		color: var(--tp-text-3);
	}

	.roles {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		margin-top: 4px;
	}

	.badges {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
		gap: var(--tp-space-3);
	}

	.badges li {
		display: grid;
		justify-items: center;
		gap: 4px;
		padding: var(--tp-space-4) var(--tp-space-3);
		border-radius: var(--tp-radius-lg);
		background: var(--tp-surface-2);
		text-align: center;
	}

	.medal {
		display: grid;
		place-items: center;
		width: 48px;
		height: 48px;
		margin-bottom: 4px;
		border-radius: 50%;
		background: linear-gradient(145deg, #f6d365, var(--tp-gold));
		color: #fff;
		box-shadow: inset 0 -2px 0 rgb(0 0 0 / 0.12);
	}

	.badges strong {
		font-size: var(--tp-text-sm);
	}

	.badges .subtle {
		font-size: var(--tp-text-xs);
	}

	.grow {
		flex: 1;
	}

	.prefs {
		display: grid;
		gap: var(--tp-space-4);
	}

	.sub {
		display: grid;
		gap: var(--tp-space-3);
		padding-left: var(--tp-space-4);
		border-left: 2px solid var(--tp-border);
	}

	.save {
		display: flex;
		justify-content: flex-end;
	}
</style>
