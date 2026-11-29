import { identity } from '#lib/api/endpoints.ts';
import type { NodeType, OrgTreeNode } from '#lib/api/types.ts';

export interface OrgEntry {
	id: string;
	name: string;
	code: string;
	nodeType: NodeType;
	status: string;
	path: string;
	depth: number;
	parentId: string | null;
}

/** Org hierarchy directory: names for node ids and paths, and pickers scoped to a grant. */
class OrgDirectory {
	root = $state<OrgTreeNode | null>(null);
	loaded = $state(false);
	#pending: Promise<void> | null = null;

	entries = $derived(flatten(this.root));
	byId = $derived(new Map(this.entries.map((e) => [e.id, e])));

	ensure(): Promise<void> {
		if (this.loaded) return Promise.resolve();
		this.#pending ??= identity
			.tree()
			.then((tree) => {
				this.root = tree;
				this.loaded = true;
			})
			.catch(() => {})
			.finally(() => (this.#pending = null));
		return this.#pending ?? Promise.resolve();
	}

	refresh() {
		this.loaded = false;
		return this.ensure();
	}

	name(id: string | null | undefined): string {
		if (!id) return '';
		return this.byId.get(id)?.name ?? 'Unknown node';
	}

	/** Name of the node a path ends at, e.g. a grant scope or home path. */
	nameOfPath(path: string | null | undefined): string {
		const id = path?.split('/').filter(Boolean).pop();
		return id ? this.name(id) : '';
	}

	/** Breadcrumb of names for a path, root first. */
	trail(path: string | null | undefined): string[] {
		return (path ?? '')
			.split('/')
			.filter(Boolean)
			.map((id) => this.byId.get(id)?.name ?? '…');
	}

	/** Active nodes inside (and including) the given scope paths, optionally limited to some levels. */
	within(paths: string[], types?: NodeType[]): OrgEntry[] {
		return this.entries.filter(
			(e) =>
				e.status !== 'ARCHIVED' &&
				(!types || types.includes(e.nodeType)) &&
				paths.some((p) => e.path === p || e.path.startsWith(p + '/'))
		);
	}

	children(id: string): OrgEntry[] {
		return this.entries.filter((e) => e.parentId === id);
	}
}

function flatten(root: OrgTreeNode | null): OrgEntry[] {
	const out: OrgEntry[] = [];
	const walk = (n: OrgTreeNode, parentPath: string, depth: number, parentId: string | null) => {
		const path = `${parentPath}/${n.id}`;
		out.push({ id: n.id, name: n.name, code: n.code, nodeType: n.nodeType, status: n.status, path, depth, parentId });
		for (const c of n.children ?? []) walk(c, path, depth + 1, n.id);
	};
	if (root) walk(root, '', 0, null);
	return out;
}

export const NODE_LABELS: Record<NodeType, string> = {
	ORG: 'Organization',
	BU: 'Business unit',
	ACCOUNT: 'Account',
	PROJECT: 'Project'
};

export const org = new OrgDirectory();
