import {
  Box,
  Drawer,
  List,
  ListItem,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Typography,
  Avatar,
  IconButton,
  Tooltip,
  Badge,
  Menu,
  MenuItem,
  ListSubheader,
} from "@mui/material";
import {
  Logout as LogoutIcon,
  ChevronLeft as ChevronLeftIcon,
  Menu as MenuIcon,
  UnfoldMore as UnfoldMoreIcon,
  Check as CheckIcon,
} from "@mui/icons-material";
import { generatePath, useLocation, useNavigate } from "react-router-dom";
import { useState, type MouseEvent, type ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { useAuth } from "../../context/AuthContext";
import { useChildren } from "../../context/ChildrenContext";
import { useView } from "../../context/ViewContext";
import { formatPersonName, getInitials } from "../../utils/stringUtils";
import { ThemeSwitcher } from "../ui/ThemeSwitcher";
import { LanguageSwitcher } from "../ui/LanguageSwitcher";
import { useTranslation } from "react-i18next";
import { MENU_ITEMS, pathAllowedForView } from "../../constants/menuItems";
import { ROUTE_ACCESS } from "../../constants/routeAccess";
import { Logo } from "../ui/Logo";
import { APP_COLORS } from "../../constants/colors";
import { childClubAndTeamLabel, type ChildResponse } from "../../api/children";
import { getMeViews, membershipCountForHat, MY_VIEWS_QUERY_KEY } from "../../api/me";
import { HAT_RANK, ROLES, type Role } from "../../types/roles";
import { MedicalDot } from "../medical/MedicalBits";
import { useHomeworkSummary } from "../../api/homework";

const DRAWER_WIDTH = 260;
const COLLAPSED_WIDTH = 120;

const identityCardSx = (collapsed: boolean, active: boolean) => ({
  p: collapsed ? 1 : 2,
  borderTop: 1,
  borderColor: "divider",
  display: "flex",
  alignItems: "center",
  justifyContent: collapsed ? "center" : "flex-start",
  gap: 1.5,
  cursor: "pointer",
  bgcolor: active ? APP_COLORS.sideBarButton.activeBackGround : "transparent",
  "&:hover": { bgcolor: active ? APP_COLORS.sideBarButton.activeHoverBackGround : "action.hover" },
  transition: "background-color 0.2s ease",
});

const IdentityCard = ({
  collapsed,
  name,
  caption,
  active,
  onClick,
  trailing,
  trailingWhenCollapsed = false,
  badge,
}: {
  collapsed: boolean;
  name: string;
  caption: string;
  active: boolean;
  onClick: (event: MouseEvent<HTMLElement>) => void;
  trailing?: ReactNode;
  /** Keeps the trailing actions under the avatar on the narrow sidebar. */
  trailingWhenCollapsed?: boolean;
  /** A small mark on the avatar's corner, for example the sport medical light. */
  badge?: ReactNode;
}) => (
  <Box
    onClick={onClick}
    sx={{
      ...identityCardSx(collapsed, active),
      ...(collapsed && trailingWhenCollapsed ? { flexDirection: "column", gap: 1 } : {}),
    }}
  >
    <Box sx={{ position: "relative", flexShrink: 0 }}>
      <Tooltip title={collapsed ? name : ""} placement="right">
        <Avatar sx={{ bgcolor: "#0f766e", width: 40, height: 40, fontSize: "1rem" }}>
          {getInitials(name)}
        </Avatar>
      </Tooltip>
      {badge && (
        <Box sx={{ position: "absolute", top: -1, right: -1, display: "flex" }}>{badge}</Box>
      )}
    </Box>
    {!collapsed && (
      <>
        <Box sx={{ flexGrow: 1, minWidth: 0, overflow: "hidden" }}>
          <Typography variant="body2" fontWeight="bold" noWrap title={name}>
            {name}
          </Typography>
          <Typography
            variant="caption"
            sx={{ color: "#10b981", textTransform: "capitalize" }}
            noWrap
          >
            {caption}
          </Typography>
        </Box>
        {trailing}
      </>
    )}
    {collapsed && trailingWhenCollapsed && trailing}
  </Box>
);

export const Sidebar = () => {
  const { t } = useTranslation();
  const { user, logout } = useAuth();
  const { hats, activeView, setActiveView } = useView();
  const { childrenList, selected: selectedChild, select } = useChildren();
  const navigate = useNavigate();
  const location = useLocation();
  const [collapsed, setCollapsed] = useState(false);
  const [childMenuAnchor, setChildMenuAnchor] = useState<HTMLElement | null>(null);
  const [hatMenuAnchor, setHatMenuAnchor] = useState<HTMLElement | null>(null);
  const { data: views } = useQuery({
    queryKey: MY_VIEWS_QUERY_KEY,
    queryFn: getMeViews,
    enabled: Boolean(user),
  });

  // The platform admin reviews no homework, so there is no number to show for that view.
  const homeworkView = activeView != null && activeView !== ROLES.FAN && activeView !== ROLES.ADMIN ? activeView.toUpperCase() : null;
  const { data: homeworkSummary } = useHomeworkSummary(homeworkView);
  // The recipient sees what to do, the staff what to review. For a parent it adds up every child.
  const homeworkCount = activeView === ROLES.PLAYER || activeView === ROLES.PARENT
    ? homeworkSummary?.open ?? 0
    : homeworkSummary?.toReview ?? 0;

  const orderedHats = HAT_RANK.filter((hat) => hats.includes(hat));
  const canSwitchHats = orderedHats.length > 1;
  const showChildCard = activeView === ROLES.PARENT && Boolean(selectedChild);

  const visibleMenuItems = MENU_ITEMS.filter((item) =>
    activeView != null && item.allowedRoles.includes(activeView),
  );

  const chooseHat = (hat: Role) => {
    setActiveView(hat);
    setHatMenuAnchor(null);
    if (!pathAllowedForView(location.pathname, hat)) {
      navigate(ROUTE_ACCESS.dashboard.path);
    }
  };

  const currentWidth = collapsed ? COLLAPSED_WIDTH : DRAWER_WIDTH;
  const userName = user?.firstName || user?.lastName ? formatPersonName(user?.firstName, user?.lastName) : (user?.name ?? "");

  return (
    <Drawer
      variant="permanent"
      sx={{
        width: currentWidth,
        flexShrink: 0,
        transition: "width 0.25s ease",
        "& .MuiDrawer-paper": {
          width: currentWidth,
          boxSizing: "border-box",
          bgcolor: "background.paper",
          borderRight: 1,
          borderColor: "divider",
          display: "flex",
          flexDirection: "column",
          justifyContent: "space-between",
          overflowX: "hidden",
          // Only the main content scrolls; the sidebar always fits the viewport.
          overflowY: "hidden",
          transition: "width 0.25s ease",
        },
      }}
    >
      <Box>
        {/* Logo + toggle */}
        <Box
          sx={{
            px: collapsed ? 1 : 2,
            py: 1.5,
            display: "flex",
            alignItems: "center",
            justifyContent: collapsed ? "center" : "space-between",
            gap: 1,
          }}
        >
          {!collapsed && (
            <Box sx={{ display: "flex", alignItems: "center", gap: 1.5 }}>
              <Logo />
              <Typography
                sx={{
                  fontWeight: 900,
                  fontSize: "1.5rem",
                  letterSpacing: "0.08em",
                  textTransform: "uppercase",
                  color: "text.primary",
                  whiteSpace: "nowrap",
                  fontStyle: "italic",
                  lineHeight: 1,
                }}
              >
                Kixify
              </Typography>
            </Box>
          )}

          {collapsed && <Logo />}

          <IconButton
            onClick={() => setCollapsed((prev) => !prev)}
            size="small"
            sx={{ color: "text.secondary", flexShrink: 0 }}
          >
            {collapsed ? <MenuIcon fontSize="small" /> : <ChevronLeftIcon fontSize="small" />}
          </IconButton>
        </Box>

        {/* Menu items */}
        <List sx={{ px: collapsed ? 0.5 : 2 }}>
          {visibleMenuItems.map((item) => {
            const isActive = location.pathname === item.path;

            return (
              <ListItem key={t(item.translationKey)} disablePadding sx={{ mb: 0.5 }}>
                <Tooltip title={collapsed ? t(item.translationKey) : ""} placement="right">
                  <ListItemButton
                    onClick={() => navigate(item.path)}
                    sx={{
                      borderRadius: 2,
                      justifyContent: collapsed ? "center" : "flex-start",
                      px: collapsed ? 1 : 2,
                      bgcolor: isActive ? APP_COLORS.sideBarButton.activeBackGround : "transparent",
                      color: isActive ? APP_COLORS.sideBarButton.active : "text.secondary",
                      "&:hover": {
                        bgcolor: isActive
                          ? APP_COLORS.sideBarButton.activeHoverBackGround
                          : "action.hover",
                      },
                    }}
                  >
                    <ListItemIcon
                      sx={{
                        color: "inherit",
                        minWidth: collapsed ? 0 : 40,
                        justifyContent: "center",
                      }}
                    >
                      {item.path === "/homework"
                        ? <Badge badgeContent={homeworkCount} max={99} color="warning">{item.icon}</Badge>
                        : item.icon}
                    </ListItemIcon>
                    {!collapsed && (
                      <ListItemText
                        primary={t(item.translationKey)}
                        slotProps={{
                          primary: { fontWeight: isActive ? 600 : 400 },
                        }}
                      />
                    )}
                  </ListItemButton>
                </Tooltip>
              </ListItem>
            );
          })}
        </List>
      </Box>

      <Box sx={{ display: "flex", flexDirection: "column" }}>
        {/* Theme / language switchers */}
        {!collapsed && (
          <Box sx={{ px: 2, py: 1, display: "flex", justifyContent: "flex-start" }}>
            <ThemeSwitcher />
            <LanguageSwitcher />
          </Box>
        )}

        {showChildCard && selectedChild && (
          <IdentityCard
            collapsed={collapsed}
            name={formatPersonName(selectedChild.firstName, selectedChild.lastName)}
            caption={t("children.role")}
            active={location.pathname === `/children/${selectedChild.profileId}`}
            badge={selectedChild.medicalRequired ? (
              <Box component="span" sx={{ display: "inline-flex", gap: 0.5 }}>
                <MedicalDot
                  status={selectedChild.medicalStatus}
                  result={selectedChild.medicalResult}
                  validUntil={selectedChild.medicalValidUntil}
                  daysRemaining={selectedChild.medicalDaysRemaining}
                  size={12}
                />
              </Box>
            ) : undefined}
            onClick={(event) => {
              if (collapsed && childrenList.length > 1) {
                setChildMenuAnchor(event.currentTarget);
                return;
              }
              navigate(generatePath(ROUTE_ACCESS.children.path, { profileId: selectedChild.profileId }));
            }}
            trailing={
              childrenList.length > 1 ? (
                <Tooltip title={t("children.switch")} placement="right">
                  <Box
                    onClick={(event: MouseEvent<HTMLDivElement>) => {
                      event.stopPropagation();
                      setChildMenuAnchor(event.currentTarget);
                    }}
                    role="button"
                    aria-label={t("children.switch")}
                    sx={{
                      width: 40,
                      height: 40,
                      flexShrink: 0,
                      display: "flex",
                      alignItems: "center",
                      justifyContent: "center",
                      borderRadius: 1.5,
                      color: APP_COLORS.sideBarButton.active,
                      bgcolor: APP_COLORS.sideBarButton.activeBackGround,
                      border: "1px solid",
                      borderColor: "rgba(16, 185, 129, 0.28)",
                      transition: "background-color 0.2s ease",
                      "&:hover": {
                        bgcolor: APP_COLORS.sideBarButton.activeHoverBackGround,
                      },
                    }}
                  >
                    <UnfoldMoreIcon sx={{ fontSize: 22 }} />
                  </Box>
                </Tooltip>
              ) : undefined
            }
          />
        )}

        <IdentityCard
          collapsed={collapsed}
          name={userName}
          caption={activeView ? t(`roles.${activeView}`) : ""}
          active={location.pathname === "/user"}
          onClick={() => navigate(ROUTE_ACCESS.user.path)}
          trailingWhenCollapsed
          trailing={
            <Box sx={{ display: "flex", alignItems: "center", gap: 0.5, flexShrink: 0 }}>
              {canSwitchHats ? (
                <Tooltip title={t("sidebar.switch-view")} placement="top">
                  <IconButton
                    aria-label={t("sidebar.switch-view")}
                    onClick={(event) => {
                      event.stopPropagation();
                      setHatMenuAnchor(event.currentTarget);
                    }}
                    sx={{
                      width: 32,
                      height: 32,
                      borderRadius: 1.5,
                      color: APP_COLORS.sideBarButton.active,
                      bgcolor: APP_COLORS.sideBarButton.activeBackGround,
                      border: "1px solid",
                      borderColor: "rgba(16, 185, 129, 0.28)",
                      "&:hover": {
                        bgcolor: APP_COLORS.sideBarButton.activeHoverBackGround,
                      },
                    }}
                  >
                    <UnfoldMoreIcon sx={{ fontSize: 18 }} />
                  </IconButton>
                </Tooltip>
              ) : null}
              <Tooltip title={t("sidebar.logout")} placement="top">
                <IconButton
                  aria-label={t("sidebar.logout")}
                  onClick={(event) => {
                    event.stopPropagation();
                    logout();
                  }}
                  sx={{ width: 32, height: 32, borderRadius: 1.5, color: "text.secondary", "&:hover": { color: "error.main" } }}
                >
                  <LogoutIcon sx={{ fontSize: 18 }} />
                </IconButton>
              </Tooltip>
            </Box>
          }
        />
      </Box>
      <Menu
        anchorEl={childMenuAnchor}
        open={Boolean(childMenuAnchor)}
        onClose={() => setChildMenuAnchor(null)}
        anchorOrigin={{ vertical: "top", horizontal: "center" }}
        transformOrigin={{ vertical: "bottom", horizontal: "center" }}
      >
        {childrenList.map((child: ChildResponse) => {
          const name = formatPersonName(child.firstName, child.lastName);
          return (
            <MenuItem
              key={child.profileId}
              selected={child.profileId === selectedChild?.profileId}
              onClick={() => {
                select(child.profileId);
                setChildMenuAnchor(null);
                if (location.pathname.startsWith("/children/")) {
                  navigate(generatePath(ROUTE_ACCESS.children.path, { profileId: child.profileId }));
                }
              }}
            >
              <ListItemText
                primary={
                  <Box component="span" sx={{ display: "inline-flex", alignItems: "center", gap: 1 }}>
                    {name}
                    {child.medicalRequired && (
                      <MedicalDot
                        status={child.medicalStatus}
                        result={child.medicalResult}
                        validUntil={child.medicalValidUntil}
                        daysRemaining={child.medicalDaysRemaining}
                      />
                    )}
                  </Box>
                }
                secondary={
                  childClubAndTeamLabel(child) || t("children.no-team")
                }
              />
            </MenuItem>
          );
        })}
      </Menu>
      <Menu
        anchorEl={hatMenuAnchor}
        open={Boolean(hatMenuAnchor)}
        onClose={() => setHatMenuAnchor(null)}
        anchorOrigin={{ vertical: "top", horizontal: "right" }}
        transformOrigin={{ vertical: "bottom", horizontal: "right" }}
        slotProps={{ paper: { sx: { minWidth: 240, borderRadius: 2.5, mb: 0.5 } } }}
      >
        <ListSubheader sx={{ lineHeight: "32px", bgcolor: "transparent", fontWeight: 700 }}>
          {t("sidebar.view")}
        </ListSubheader>
        {orderedHats.map((hat) => {
          const count = membershipCountForHat(hat, views);
          const active = hat === activeView;
          return (
            <MenuItem key={hat} onClick={() => chooseHat(hat)} aria-current={active ? "true" : undefined}>
              <ListItemIcon sx={{ color: APP_COLORS.sideBarButton.active }}>
                {active ? <CheckIcon fontSize="small" /> : null}
              </ListItemIcon>
              <ListItemText
                primary={t(`roles.${hat}`)}
                secondary={count === undefined ? undefined : t(`views.membership.${hat}`, { count })}
                slotProps={{ primary: { fontWeight: active ? 700 : 400 } }}
              />
            </MenuItem>
          );
        })}
      </Menu>
    </Drawer>
  );
};
