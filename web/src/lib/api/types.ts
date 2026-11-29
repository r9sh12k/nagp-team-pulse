/**
 * Wire types of the TeamPulse public API (Backend.md §8.2), mirrored from the service DTOs.
 * Decimals arrive as JSON numbers; dates are ISO strings (instants UTC, local dates yyyy-MM-dd).
 */

export type Uuid = string;
export type IsoInstant = string;
export type IsoDate = string;
export type LocalTime = string;

export interface CursorPage<T> {
	items: T[];
	nextCursor: string | null;
}

export interface Problem {
	type?: string;
	title?: string;
	status?: number;
	detail?: string;
	instance?: string;
	traceId?: string;
	errors?: { field?: string; message?: string; code?: string }[];
}

/* ---- identity ---- */

export type Role = 'EMPLOYEE' | 'TEAM_LEAD' | 'MANAGER' | 'WELLNESS_ADMIN' | 'ORG_ADMIN' | 'SUPPORT_OPS';
export type NodeType = 'ORG' | 'BU' | 'ACCOUNT' | 'PROJECT';
export type Permission =
	| 'TEAM_GOAL_MANAGE'
	| 'CHALLENGE_MANAGE'
	| 'INSIGHT_VIEW_AGGREGATES'
	| 'CATALOG_MANAGE'
	| 'BADGE_MANAGE'
	| 'ORG_MANAGE'
	| 'AUDIT_VIEW'
	| 'OPS_TOOLING';

export interface Profile {
	id: Uuid;
	displayName: string;
	email: string;
	homePath: string | null;
	grants: string[];
	timezone: string;
}

export interface BffMe {
	profile: Profile;
	csrfHeaderName: string;
	csrfToken: string;
}

export interface OrgTreeNode {
	id: Uuid;
	nodeType: NodeType;
	code: string;
	name: string;
	status: string;
	children: OrgTreeNode[];
}

export interface OrgNodeView {
	id: Uuid;
	nodeType: NodeType;
	parentId: Uuid | null;
	code: string;
	name: string;
	path: string;
	status: string;
	version: number;
	costCentre: string | null;
	clientName: string | null;
	startDate: IsoDate | null;
	endDate: IsoDate | null;
}

export interface EmployeeView {
	id: Uuid;
	employeeNo: string;
	email: string;
	displayName: string;
	timezone: string;
	status: 'ACTIVE' | 'LEAVER';
	homeNodeId: Uuid | null;
	homePath: string | null;
	version: number;
}

export interface ImportJobView {
	id: Uuid;
	status: string;
	totalRows: number;
	importedRows: number;
	failedRows: number;
	errors: string | null;
}

export interface RoleView {
	code: Role;
	allowedScopeTypes: NodeType[];
	permissions: Permission[];
}

export interface RoleAssignmentView {
	id: Uuid;
	employeeId: Uuid;
	role: Role;
	scopeNodeId: Uuid;
	scopePath: string;
	source: 'MANUAL' | 'DERIVED' | string;
	grantedBy: Uuid | null;
	expiresAt: IsoInstant | null;
	revokedAt: IsoInstant | null;
}

export interface AuditEventView {
	id: Uuid;
	actorId: Uuid | null;
	action: string;
	targetType: string;
	targetId: Uuid | null;
	details: string | null;
	createdAt: IsoInstant;
}

/* ---- habit ---- */

export type HabitPeriod = 'DAILY' | 'WEEKLY';
export type HabitStatus = 'ACTIVE' | 'PAUSED' | 'ARCHIVED';
export type DayOfWeek = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

export interface ActivityType {
	code: string;
	name: string;
	unit: string;
	maxPerEvent: number;
	maxPerDay: number;
	sensitive: boolean;
	active: boolean;
}

export interface Habit {
	id: Uuid;
	name: string;
	activityType: string;
	unit: string;
	targetValue: number;
	period: HabitPeriod;
	scheduleDays: DayOfWeek[] | null;
	reminderTime: LocalTime | null;
	timezone: string;
	status: HabitStatus;
	version: number;
}

export interface TeamGoal {
	id: Uuid;
	nodeId: Uuid;
	name: string;
	activityType: string;
	unit: string;
	targetValue: number;
	period: HabitPeriod;
	startDate: IsoDate;
	endDate: IsoDate | null;
	status: 'ACTIVE' | 'ARCHIVED';
	joined: boolean;
	version: number;
}

/* ---- event tracking ---- */

export interface Activity {
	id: Uuid;
	habitId: Uuid | null;
	teamGoalId: Uuid | null;
	activityType: string;
	quantity: number;
	unit: string;
	occurredAt: IsoInstant;
	localDate: IsoDate;
	status: 'COMPLETED' | 'RETRACTED';
	/** When it was logged; starts the 24-hour undo window (entries can be backdated). */
	recordedAt?: IsoInstant | null;
}

export interface Streak {
	habitId: Uuid;
	current: number;
	longest: number;
	period: string;
	lastMetPeriod: string | null;
}

export interface HabitProgress {
	habitId: Uuid;
	activityType: string;
	unit: string;
	period: string;
	target: number;
	total: number;
	percent: number;
	met: boolean;
}

/* ---- challenge ---- */

export type ChallengeStatus = 'DRAFT' | 'PUBLISHED' | 'ACTIVE' | 'COMPLETED' | 'CANCELLED';
export type ScoringMetric = 'SUM_QUANTITY' | 'ACTIVE_DAYS' | 'COUNT_EVENTS';

export interface Challenge {
	id: Uuid;
	name: string;
	description: string | null;
	scopeNodeId: Uuid;
	teamLevel: NodeType;
	activityTypes: string[];
	metric: ScoringMetric;
	dailyCap: number | null;
	goalValue: number | null;
	startDate: IsoDate;
	endDate: IsoDate;
	minTeamSize: number;
	status: ChallengeStatus;
	version: number;
}

export interface ChallengeRequest {
	scopeNodeId: Uuid;
	name: string;
	description?: string | null;
	teamLevel: NodeType;
	activityTypes: string[];
	metric: ScoringMetric;
	dailyCap?: number | null;
	goalValue?: number | null;
	startDate: IsoDate;
	endDate: IsoDate;
	minTeamSize?: number | null;
}

export interface Enrollment {
	challengeId: Uuid;
	teamNodeId: Uuid;
	alias: string | null;
	leaderboardOptIn: boolean;
	status: 'ACTIVE' | 'LEFT';
}

export interface TeamStanding {
	teamNodeId: Uuid;
	rank: number | null;
	score: number | null;
	participationRate: number | null;
	enoughParticipants: boolean;
}

export interface Leaderboard {
	type: 'team' | 'individual';
	team: { standings: TeamStanding[]; myTeamNodeId: Uuid | null } | null;
	individuals: { alias: string; points: number }[] | null;
}

export interface MyChallengeProgress {
	challengeId: Uuid;
	teamNodeId: Uuid;
	points: number;
	progressPercent: number | null;
}

export interface AwardedBadge {
	code: string;
	name: string;
	awardedAt: IsoInstant;
}

export type BadgeRuleType =
	| 'STREAK_REACHED'
	| 'FIRST_ACTIVITY'
	| 'TOTAL_QUANTITY'
	| 'CHALLENGE_COMPLETED'
	| 'TEAM_PODIUM';

export interface BadgeDefinition {
	code: string;
	name: string;
	description: string | null;
	ruleType: BadgeRuleType;
	threshold: number | null;
	activityType: string | null;
	active: boolean;
}

/* ---- insight ---- */

export type Granularity = 'day' | 'week' | 'month';

export interface PersonalPoint {
	period: string;
	sum: number;
	events: number;
}

export interface ShownCell {
	key: string;
	sum: number | null;
	events: number | null;
	participants: number | null;
	suppressed: boolean;
}

export interface ChildBreakdown {
	nodeId: Uuid;
	name: string;
	value: ShownCell;
}

export interface TeamGoalProgress {
	goalId: Uuid;
	date: IsoDate;
	target: number | null;
	value: ShownCell;
	percent: number | null;
}

/* ---- notification ---- */

export type NotificationType =
	| 'REMINDER'
	| 'STREAK_MILESTONE'
	| 'BADGE_AWARDED'
	| 'CHALLENGE_PUBLISHED'
	| 'CHALLENGE_PROGRESS'
	| 'CHALLENGE_COMPLETED';

export interface NotificationItem {
	id: Uuid;
	type: NotificationType;
	title: string;
	body: string;
	createdAt: IsoInstant;
	readAt: IsoInstant | null;
}

export interface Inbox {
	items: NotificationItem[];
	nextCursor: string | null;
	unreadCount: number;
}

export interface NotificationPreferences {
	emailEnabled: boolean;
	quietStart: LocalTime | null;
	quietEnd: LocalTime | null;
	emailOptOuts: NotificationType[];
}
