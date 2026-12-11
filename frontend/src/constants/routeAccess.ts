import { ROLES, type Role } from "../types/roles";

export interface RouteAccess {
  path: string;
  roles: readonly Role[];
}

const EVERYONE: readonly Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN, ROLES.COACH, ROLES.PLAYER, ROLES.PARENT, ROLES.FAN];
const WITHOUT_FANS: readonly Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN, ROLES.COACH, ROLES.PLAYER, ROLES.PARENT];
const STAFF: readonly Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN, ROLES.COACH];
const TEAM_VIEWERS: readonly Role[] = [ROLES.ADMIN, ROLES.COACH, ROLES.PLAYER, ROLES.PARENT];
const CLUB_STAFF: readonly Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN];
const ADMIN_ONLY: readonly Role[] = [ROLES.ADMIN];
const PARENT_ONLY: readonly Role[] = [ROLES.PARENT];

/**
 * The routes of the pages and which view (role) may open them. A single source for the route guard (App.tsx, ViewRoute),
 * for the sidebar menu (menuItems.tsx) and for the places that navigate to a page, so they cannot diverge.
 *
 * The roles of the dashboard apply to the menu only: App deliberately does not guard the `/` route, because ViewRoute
 * redirects to `/` when it denies access, and a guarded `/` would cause an infinite redirect.
 *
 * It governs the UI only: the actual authorization is enforced by the backend.
 */
export const ROUTE_ACCESS = {
  dashboard: { path: "/", roles: EVERYONE },
  children: { path: "/children/:profileId", roles: PARENT_ONLY },
  matches: { path: "/matches", roles: EVERYONE },
  matchAnalyzer: { path: "/matches/:id", roles: EVERYONE },
  clipViewer: { path: "/clip/:clipId", roles: EVERYONE },
  user: { path: "/user", roles: EVERYONE },
  travel: { path: "/travel", roles: WITHOUT_FANS },
  homework: { path: "/homework", roles: WITHOUT_FANS },
  homeworkAssignment: { path: "/homework/assignments/:assignmentId", roles: WITHOUT_FANS },
  homeworkNew: { path: "/homework/new", roles: STAFF },
  homeworkDetail: { path: "/homework/:homeworkId", roles: STAFF },
  homeworkEdit: { path: "/homework/:homeworkId/edit", roles: STAFF },
  clubs: { path: "/clubs", roles: CLUB_STAFF },
  teams: { path: "/teams", roles: TEAM_VIEWERS },
  chat: { path: "/chat", roles: WITHOUT_FANS },
  cups: { path: "/cups", roles: EVERYONE },
  cupDetail: { path: "/cups/:cupId", roles: EVERYONE },
  admin: { path: "/admin", roles: ADMIN_ONLY },
} as const satisfies Record<string, RouteAccess>;
