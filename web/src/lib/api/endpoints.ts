import { http, newIdempotencyKey, type RequestOptions } from './client';
import type * as T from './types';

/** One typed function per public endpoint (Backend.md §8.2), grouped by owning service. */

type Sig = { signal?: AbortSignal };
type Page = { limit?: number; cursor?: string | null };

export const bff = {
	me: (o?: Sig) => http.get<T.BffMe>('/bff/me', o)
};

export const identity = {
	tree: (o?: Sig & { rootId?: string; depth?: number }) =>
		http.get<T.OrgTreeNode>('/api/v1/org/tree', { signal: o?.signal, query: { rootId: o?.rootId, depth: o?.depth } }),
	node: (id: string, o?: Sig) => http.get<T.OrgNodeView>(`/api/v1/org/nodes/${id}`, o),
	createNode: (body: {
		nodeType: T.NodeType;
		parentId: string;
		code: string;
		name: string;
		costCentre?: string;
		clientName?: string;
	}) => http.post<T.OrgNodeView>('/api/v1/org/nodes', body),
	updateNode: (id: string, version: number, body: { name?: string; costCentre?: string; clientName?: string }) =>
		http.patch<T.OrgNodeView>(`/api/v1/org/nodes/${id}`, body, { version }),
	archiveNode: (id: string, cascade = false) =>
		http.post<T.OrgNodeView>(`/api/v1/org/nodes/${id}/archive`, undefined, { query: { cascade } }),

	employees: (q: { q?: string; status?: string } & Page, o?: Sig) =>
		http.get<T.CursorPage<T.EmployeeView>>('/api/v1/employees', { ...o, query: q }),
	employee: (id: string, o?: Sig) => http.get<T.EmployeeView>(`/api/v1/employees/${id}`, o),
	createEmployee: (body: {
		employeeNo: string;
		email: string;
		displayName: string;
		timezone?: string;
		homeNodeId?: string;
		projectRole?: string;
	}) => http.post<T.EmployeeView>('/api/v1/employees', body),
	offboard: (id: string) => http.post<T.EmployeeView>(`/api/v1/employees/${id}/offboard`),
	/** Admin sets or resets someone's password (never their own). */
	setPassword: (id: string, password: string) => http.put<void>(`/api/v1/employees/${id}/password`, { password }),
	/** The signed-in employee changes their own password. */
	changePassword: (currentPassword: string, newPassword: string) =>
		http.post<void>('/api/v1/me/password', { currentPassword, newPassword }),
	changeHome: (id: string, body: { nodeId: string; projectRole?: string }) =>
		http.put<T.EmployeeView>(`/api/v1/employees/${id}/primary-membership`, body),
	importEmployees: (file: File) => {
		const form = new FormData();
		form.append('file', file);
		return http.post<T.ImportJobView>('/api/v1/employee-imports', form);
	},
	importStatus: (jobId: string, o?: Sig) => http.get<T.ImportJobView>(`/api/v1/employee-imports/${jobId}`, o),

	roles: (o?: Sig) => http.get<T.RoleView[]>('/api/v1/roles', o),
	assignments: (q: { employeeId?: string; includeRevoked?: boolean } & Page, o?: Sig) =>
		http.get<T.CursorPage<T.RoleAssignmentView>>('/api/v1/role-assignments', { ...o, query: q }),
	grant: (body: { employeeId: string; role: T.Role; scopeNodeId: string; expiresAt?: string | null }) =>
		http.post<T.RoleAssignmentView>('/api/v1/role-assignments', body),
	revoke: (id: string) => http.del<T.RoleAssignmentView>(`/api/v1/role-assignments/${id}`),
	audit: (q: { from?: string; to?: string; actor?: string } & Page, o?: Sig) =>
		http.get<T.CursorPage<T.AuditEventView>>('/api/v1/audit-events', { ...o, query: q })
};

export const habits = {
	activityTypes: (o?: Sig & { includeInactive?: boolean }) =>
		http.get<T.ActivityType[]>('/api/v1/activity-types', {
			signal: o?.signal,
			query: { includeInactive: o?.includeInactive }
		}),
	upsertActivityType: (code: string, body: Omit<T.ActivityType, 'code'>) =>
		http.put<T.ActivityType>(`/api/v1/activity-types/${code}`, body),

	list: (
		q: { activityType?: string[]; status?: T.HabitStatus[]; from?: string; to?: string; q?: string } & Page,
		o?: Sig
	) => http.get<T.CursorPage<T.Habit>>('/api/v1/habits', { ...o, query: q }),
	get: (id: string, o?: Sig) => http.get<T.Habit>(`/api/v1/habits/${id}`, o),
	create: (body: {
		name: string;
		activityType: string;
		targetValue: number;
		period: T.HabitPeriod;
		scheduleDays?: T.DayOfWeek[] | null;
		reminderTime?: string | null;
	}) => http.post<T.Habit>('/api/v1/habits', body),
	update: (
		id: string,
		version: number,
		body: {
			name: string;
			targetValue: number;
			period: T.HabitPeriod;
			scheduleDays?: T.DayOfWeek[] | null;
			reminderTime?: string | null;
			status?: T.HabitStatus;
		}
	) => http.patch<T.Habit>(`/api/v1/habits/${id}`, body, { version }),
	archive: (id: string) => http.del(`/api/v1/habits/${id}`),

	teamGoals: (q: { nodeId?: string; status?: string[] } & Page, o?: Sig) =>
		http.get<T.CursorPage<T.TeamGoal>>('/api/v1/team-goals', { ...o, query: q }),
	createTeamGoal: (body: {
		nodeId: string;
		name: string;
		activityType: string;
		targetValue: number;
		period: T.HabitPeriod;
		startDate: string;
		endDate?: string | null;
	}) => http.post<T.TeamGoal>('/api/v1/team-goals', body),
	archiveTeamGoal: (id: string) => http.del(`/api/v1/team-goals/${id}`),
	joinTeamGoal: (id: string) => http.post<T.TeamGoal>(`/api/v1/team-goals/${id}/participants/me`),
	leaveTeamGoal: (id: string) => http.del(`/api/v1/team-goals/${id}/participants/me`)
};

export const tracking = {
	log: (
		body: {
			habitId?: string | null;
			teamGoalId?: string | null;
			activityType: string;
			quantity: number;
			unit: string;
			occurredAt: string;
			source?: 'MANUAL';
		},
		idempotencyKey = newIdempotencyKey()
	) => http.post<T.Activity>('/api/v1/activities', { source: 'MANUAL', ...body }, { idempotencyKey }),
	retract: (id: string) => http.del(`/api/v1/activities/${id}`),
	history: (q: { from?: string; to?: string; activityType?: string[] } & Page, o?: Sig) =>
		http.get<T.CursorPage<T.Activity>>('/api/v1/me/activities', { ...o, query: q }),
	streaks: (o?: Sig) => http.get<T.Streak[]>('/api/v1/me/streaks', o),
	progress: (date?: string, o?: Sig) =>
		http.get<T.HabitProgress[]>('/api/v1/me/progress', { ...o, query: { date } })
};

export const challenges = {
	list: (
		q: {
			view?: 'eligible' | 'managed';
			status?: T.ChallengeStatus[];
			activityType?: string[];
			from?: string;
			to?: string;
		} & Page,
		o?: Sig
	) => http.get<T.CursorPage<T.Challenge>>('/api/v1/challenges', { ...o, query: q }),
	get: (id: string, o?: Sig) => http.get<T.Challenge>(`/api/v1/challenges/${id}`, o),
	create: (body: T.ChallengeRequest) => http.post<T.Challenge>('/api/v1/challenges', body),
	update: (id: string, version: number, body: T.ChallengeRequest) =>
		http.patch<T.Challenge>(`/api/v1/challenges/${id}`, body, { version }),
	publish: (id: string) => http.post<T.Challenge>(`/api/v1/challenges/${id}/publish`),
	cancel: (id: string) => http.post<T.Challenge>(`/api/v1/challenges/${id}/cancel`),
	join: (id: string, body: { alias?: string | null; leaderboardOptIn: boolean }) =>
		http.post<T.Enrollment>(`/api/v1/challenges/${id}/enrollments`, body, {
			idempotencyKey: newIdempotencyKey()
		}),
	updateEnrollment: (id: string, body: { alias?: string | null; leaderboardOptIn: boolean }) =>
		http.patch<T.Enrollment>(`/api/v1/challenges/${id}/enrollments/me`, body),
	leave: (id: string) => http.del(`/api/v1/challenges/${id}/enrollments/me`),
	leaderboard: (id: string, type: 'team' | 'individual', o?: Sig & { limit?: number }) =>
		http.get<T.Leaderboard>(`/api/v1/challenges/${id}/leaderboard`, {
			signal: o?.signal,
			query: { type, limit: o?.limit }
		}),
	myProgress: (id: string, o?: Sig) => http.get<T.MyChallengeProgress>(`/api/v1/challenges/${id}/progress/me`, o),
	myBadges: (o?: Sig) => http.get<T.AwardedBadge[]>('/api/v1/me/badges', o),
	badgeDefinitions: (o?: Sig) => http.get<T.BadgeDefinition[]>('/api/v1/badge-definitions', o),
	createBadge: (body: T.BadgeDefinition) => http.post<T.BadgeDefinition>('/api/v1/badge-definitions', body),
	updateBadge: (code: string, body: Omit<T.BadgeDefinition, 'code'>) =>
		http.patch<T.BadgeDefinition>(`/api/v1/badge-definitions/${code}`, body),
	publishBadges: () => http.post<{ ruleVersion: number; rules: number }>('/api/v1/badge-definitions/publish')
};

export const insights = {
	mine: (q: { from?: string; to?: string; activityType?: string; granularity?: T.Granularity }, o?: Sig) =>
		http.get<T.PersonalPoint[]>('/api/v1/me/insights/trends', { ...o, query: q }),
	node: (
		id: string,
		q: { from?: string; to?: string; activityType?: string; granularity?: T.Granularity },
		o?: Sig
	) => http.get<T.ShownCell[]>(`/api/v1/insights/nodes/${id}/trends`, { ...o, query: q }),
	children: (id: string, q: { period: string; activityType?: string; granularity?: T.Granularity }, o?: Sig) =>
		http.get<T.ChildBreakdown[]>(`/api/v1/insights/nodes/${id}/children`, { ...o, query: q }),
	teamGoal: (id: string, date?: string, o?: Sig) =>
		http.get<T.TeamGoalProgress>(`/api/v1/insights/team-goals/${id}/progress`, { ...o, query: { date } })
};

export const notifications = {
	inbox: (q: { unread?: boolean } & Page, o?: Sig) =>
		http.get<T.Inbox>('/api/v1/me/notifications', { ...o, query: q }),
	markRead: (id: string) => http.post(`/api/v1/me/notifications/${id}/read`),
	markAllRead: () => http.post<{ marked: number }>('/api/v1/me/notifications/read-all'),
	preferences: (o?: Sig) => http.get<T.NotificationPreferences>('/api/v1/me/notification-preferences', o),
	savePreferences: (body: T.NotificationPreferences) =>
		http.put<T.NotificationPreferences>('/api/v1/me/notification-preferences', body)
};

export type { RequestOptions };
