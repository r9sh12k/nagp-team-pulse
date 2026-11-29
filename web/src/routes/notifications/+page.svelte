<script lang="ts">
	import type { Component } from 'svelte';
	import { Award, Bell, BellRing, CheckCheck, Flame, Megaphone, Settings2, TrendingUp, Trophy } from '@lucide/svelte';
	import { page } from '$app/state';
	import { notifications } from '#lib/api/endpoints.ts';
	import type { NotificationItem, NotificationType } from '#lib/api/types.ts';
	import { inbox } from '#lib/stores/inbox.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { relative } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';

	const ICONS: Record<NotificationType, Component<{ size?: number }>> = {
		REMINDER: BellRing,
		STREAK_MILESTONE: Flame,
		BADGE_AWARDED: Award,
		CHALLENGE_PUBLISHED: Megaphone,
		CHALLENGE_PROGRESS: TrendingUp,
		CHALLENGE_COMPLETED: Trophy
	};

	const unreadOnly = $derived(page.url.searchParams.get('filter') === 'unread');
	let extra = $state<NotificationItem[]>([]);
	let cursor = $state<string | null>(null);
	let loadingMore = $state(false);

	const list = resource(async (signal) => {
		const res = await notifications.inbox({ unread: unreadOnly, limit: 30 }, { signal });
		extra = [];
		cursor = res.nextCursor;
		inbox.unread = res.unreadCount;
		return res.items;
	});

	const items = $derived([...(list.data ?? []), ...extra]);

	async function more() {
		if (!cursor) return;
		loadingMore = true;
		// The filters may change while this page loads: then the result belongs to the old list
		const base = list.data;
		try {
			const res = await notifications.inbox({ unread: unreadOnly, limit: 30, cursor });
			if (list.data !== base) return;
			extra = [...extra, ...res.items];
			cursor = res.nextCursor;
		} finally {
			loadingMore = false;
		}
	}

	async function markRead(n: NotificationItem) {
		if (n.readAt) return;
		n.readAt = new Date().toISOString();
		inbox.unread = Math.max(0, inbox.unread - 1);
		try {
			await notifications.markRead(n.id);
		} catch (err) {
			n.readAt = null;
			inbox.unread++;
			toast.error(err);
		}
	}

	async function markAll() {
		try {
			const { marked } = await notifications.markAllRead();
			inbox.unread = 0;
			list.reload();
			if (marked) toast.success(`Marked ${marked} as read`);
		} catch (err) {
			toast.error(err);
		}
	}
</script>

<div class="stack narrow">
	<PageHeader title="Notifications">
		{#snippet actions()}
			<Button variant="ghost" href="/profile#notifications" icon aria-label="Notification settings"><Settings2 /></Button>
			<Button disabled={inbox.unread === 0} onclick={markAll}><CheckCheck />Mark all read</Button>
		{/snippet}
	</PageHeader>

	<Segmented
		label="Filter"
		value={unreadOnly ? 'unread' : 'all'}
		onchange={(v) => setParams({ filter: v === 'unread' ? 'unread' : null })}
		options={[
			{ value: 'all', label: 'All' },
			{ value: 'unread', label: 'Unread', count: inbox.unread }
		]}
	/>

	{#if list.error}
		<ErrorState error={list.error} onretry={list.reload} />
	{:else if list.loading}
		<Skeleton count={5} height="64px" />
	{:else if items.length === 0}
		<Card><EmptyState icon={Bell} title={unreadOnly ? 'You’re all caught up' : 'No notifications yet'} /></Card>
	{:else}
		<ul class="inbox">
			{#each items as n (n.id)}
				{@const Icon = ICONS[n.type] ?? Bell}
				<li>
					<button class:unread={!n.readAt} onclick={() => markRead(n)}>
						<span class="icon t-{n.type.toLowerCase()}"><Icon size={16} /></span>
						<span class="txt">
							<strong>{n.title}</strong>
							<span>{n.body}</span>
						</span>
						<span class="when subtle">{relative(n.createdAt)}</span>
						{#if !n.readAt}<i class="dot" aria-label="Unread"></i>{/if}
					</button>
				</li>
			{/each}
		</ul>
		{#if cursor}
			<div class="more"><Button loading={loadingMore} onclick={more}>Load more</Button></div>
		{/if}
	{/if}
</div>

<style>
	.narrow {
		max-width: 760px;
	}

	.inbox {
		list-style: none;
		margin: 0;
		padding: 0;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		overflow: hidden;
	}

	li + li {
		border-top: 1px solid var(--tp-border);
	}

	button {
		display: flex;
		align-items: flex-start;
		gap: var(--tp-space-4);
		width: 100%;
		padding: var(--tp-space-4) var(--tp-space-5);
		border: 0;
		background: transparent;
		text-align: left;
		cursor: default;
	}

	button.unread {
		cursor: pointer;
		background: color-mix(in srgb, var(--tp-accent-soft) 45%, transparent);
	}

	button:hover {
		background: var(--tp-surface-2);
	}

	.icon {
		display: grid;
		place-items: center;
		flex: none;
		width: 34px;
		height: 34px;
		border-radius: 50%;
		background: var(--tp-surface-2);
		color: var(--tp-text-2);
	}

	.t-streak_milestone {
		background: var(--tp-warning-soft);
		color: var(--tp-warning);
	}

	.t-badge_awarded,
	.t-challenge_completed {
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
	}

	.txt {
		flex: 1;
		display: grid;
		gap: 2px;
		min-width: 0;
	}

	.txt strong {
		font-weight: 500;
	}

	.unread .txt strong {
		font-weight: 600;
	}

	.txt span {
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
	}

	.when {
		font-size: var(--tp-text-xs);
		white-space: nowrap;
		padding-top: 2px;
	}

	.dot {
		width: 8px;
		height: 8px;
		margin-top: 6px;
		border-radius: 50%;
		background: var(--tp-accent);
		flex: none;
	}

	.more {
		display: flex;
		justify-content: center;
	}
</style>
