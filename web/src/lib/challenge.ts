import type { ChallengeStatus, ScoringMetric } from '#lib/api/types.ts';

export const STATUS_LABEL: Record<ChallengeStatus, string> = {
	DRAFT: 'Draft',
	PUBLISHED: 'Upcoming',
	ACTIVE: 'Live',
	COMPLETED: 'Completed',
	CANCELLED: 'Cancelled'
};

export const STATUS_TONE: Record<ChallengeStatus, 'neutral' | 'accent' | 'success' | 'warning' | 'danger' | 'outline'> = {
	DRAFT: 'outline',
	PUBLISHED: 'warning',
	ACTIVE: 'success',
	COMPLETED: 'neutral',
	CANCELLED: 'danger'
};

export const METRIC_LABEL: Record<ScoringMetric, string> = {
	SUM_QUANTITY: 'Total amount',
	ACTIVE_DAYS: 'Active days',
	COUNT_EVENTS: 'Entries'
};

export const METRIC_SCORE: Record<ScoringMetric, string> = {
	SUM_QUANTITY: 'Per person',
	ACTIVE_DAYS: 'Days per person',
	COUNT_EVENTS: 'Entries per person'
};
