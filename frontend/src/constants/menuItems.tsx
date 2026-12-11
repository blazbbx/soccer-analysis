import React from "react";
import {
  Dashboard as DashboardIcon,
  OndemandVideo as MatchesIcon,
  DirectionsCar as TravelIcon,
  AssignmentOutlined as HomeworkIcon,
  ChatBubbleOutline as ChatIcon,
  PeopleOutline as TeamsIcon,
  AdminPanelSettings as AdminIcon,
  EmojiEvents as CupsIcon,
  Business as ClubsIcon,
} from "@mui/icons-material";
import { type Role } from "../types/roles";
import { ROUTE_ACCESS, type RouteAccess } from "./routeAccess";


export interface MenuItemConfig {
  translationKey: string;
  icon: React.ReactNode;
  path: string;
  allowedRoles: readonly Role[];
}

// The route and the roles come from ROUTE_ACCESS, the same place the App builds the route guard from.
const menuItem = (translationKey: string, icon: React.ReactNode, access: RouteAccess): MenuItemConfig => ({
  translationKey,
  icon,
  path: access.path,
  allowedRoles: access.roles,
});

export const MENU_ITEMS: MenuItemConfig[] = [
  menuItem("sidebar.dashboard", <DashboardIcon />, ROUTE_ACCESS.dashboard),
  menuItem("sidebar.matches", <MatchesIcon />, ROUTE_ACCESS.matches),
  menuItem("sidebar.travel", <TravelIcon />, ROUTE_ACCESS.travel),
  menuItem("sidebar.homework", <HomeworkIcon />, ROUTE_ACCESS.homework),
  menuItem("sidebar.teamchat", <ChatIcon />, ROUTE_ACCESS.chat),
  menuItem("sidebar.clubs", <ClubsIcon />, ROUTE_ACCESS.clubs),
  menuItem("sidebar.teams", <TeamsIcon />, ROUTE_ACCESS.teams),
  menuItem("sidebar.cups", <CupsIcon />, ROUTE_ACCESS.cups),
  menuItem("sidebar.admin", <AdminIcon />, ROUTE_ACCESS.admin),
];

export const pathAllowedForView = (pathname: string, view: Role): boolean => {
  if (pathname === ROUTE_ACCESS.dashboard.path || pathname === ROUTE_ACCESS.user.path) return true;
  if (pathname.startsWith("/children/")) return ROUTE_ACCESS.children.roles.includes(view);
  if (pathname.startsWith("/clip/")) return ROUTE_ACCESS.clipViewer.roles.includes(view);
  const item = MENU_ITEMS.find(
    (entry) => pathname === entry.path || pathname.startsWith(`${entry.path}/`),
  );
  if (!item) return true;
  return item.allowedRoles.includes(view);
};
