import { useEffect, useState, type ReactElement } from "react";
import { acceptInviteOnce } from "./api/inviteAcceptOnce";
import { acceptInviteWithDetails, getInviteDetails } from "./api/children";
import { BrowserRouter, Routes, Route, Navigate } from "react-router-dom";
import { Alert } from "@mui/material";
import { useTranslation } from "react-i18next";
import { ErrorBoundary } from "./components/ErrorBoundary";
import { useAuth as useKeycloakAuth } from "react-oidc-context";
import { useAuth } from "./context/AuthContext";
import { ROLES } from "./types/roles";
import { useQueryClient } from "@tanstack/react-query";
import { ViewRoute } from "./components/auth/ViewRoute";
import { ROUTE_ACCESS, type RouteAccess } from "./constants/routeAccess";
import { MY_VIEWS_QUERY_KEY } from "./api/me";
import { MainLayout } from "./components/layout/Mainlayout";
import { Teams } from "./pages/teams/Teams";
import { Clubs } from "./pages/clubs/Clubs";
import { Cups } from "./pages/cups/Cups";
import { CupDetailPage } from "./pages/cups/CupDetailPage";
import { UserPage } from "./pages/user/UserPage";
import { Chat } from "./pages/chat/Chat";
import { AdminPage } from "./pages/admin/AdminPage";
import { MatchAnalyzer } from "./pages/matches/MatchAnalyzer";
import { Matches } from "./pages/matches/Matches";
import { DashBoard } from "./pages/dashboard/Dashboard";
import { ChildProfilePage } from "./pages/children/ChildProfilePage";
import { InviteAcceptPage } from "./pages/registration/InviteAcceptPage";
import { MY_CHILDREN_QUERY_KEY } from "./context/ChildrenContext";
import { Registration } from "./pages/registration/Registration";
import { Login } from "./pages/login/Login";
import { ClipViewer } from "./pages/clips/ClipViewer";
import { Travel } from "./pages/travel/Travel";
import { Homework } from "./pages/homework/Homework";
import { AssignmentPage } from "./pages/homework/assignee/AssignmentPage";
import { HomeworkDetail } from "./pages/homework/coach/HomeworkDetail";
import { HomeworkEditor } from "./pages/homework/coach/HomeworkEditor";
import { getGetMyTeamsQueryKey } from "./api/generated/teams/teams";
import { ApiErrorListener } from "./api/ApiErrorListener";

const PendingInviteHandler = () => {
  const auth = useKeycloakAuth();
  const { user } = useAuth();
  const queryClient = useQueryClient();
  const { t } = useTranslation();
  const [signInAgain, setSignInAgain] = useState(false);

  useEffect(() => {
    if (!auth.isAuthenticated || !user) return;
    const token = localStorage.getItem('pendingInviteToken');
    if (!token) return;
    let cancelled = false;
    getInviteDetails(token)
      .then((invite) => {
        if (cancelled) return;
        if (invite.inviteKind === "CHILD_LOGIN") {
          window.location.assign(`/registration?invitetoken=${encodeURIComponent(token)}`);
          return;
        }
        const alreadyPlayer = user.roles.includes(ROLES.PLAYER);
        const needsDetails =
          (invite.inviteKind === "PARENT" && !invite.childFirstName) ||
          (invite.inviteKind === "PLAYER_SELF" && !alreadyPlayer);
        if (needsDetails) {
          window.location.assign(`/invite-accept?token=${encodeURIComponent(token)}`);
          return;
        }
        return acceptInviteOnce(token, () => acceptInviteWithDetails(token, {})).then(async () => {
          if (cancelled) return;
          localStorage.removeItem('pendingInviteToken');
          try {
            await auth.signinSilent();
          } catch {
            setSignInAgain(true);
            return;
          }
          queryClient.invalidateQueries({ queryKey: getGetMyTeamsQueryKey() });
          queryClient.invalidateQueries({ queryKey: MY_CHILDREN_QUERY_KEY });
          queryClient.invalidateQueries({ queryKey: MY_VIEWS_QUERY_KEY });
        });
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [auth.isAuthenticated, queryClient, auth, user]);

  if (!signInAgain) return null;
  return (
    <Alert severity="error" sx={{ m: 2 }}>
      {t("registration.signin-again")}
    </Alert>
  );
};


// One route behind the view guard: the path and the allowed views both come from the same ROUTE_ACCESS entry.
const guardedRoute = (access: RouteAccess, element: ReactElement) => (
  <Route element={<ViewRoute allowedViews={access.roles} />}>
    <Route path={access.path} element={element} />
  </Route>
);

export default function App() {
  return (
    <ErrorBoundary>
    <BrowserRouter>
      <ApiErrorListener />
      <PendingInviteHandler />
      <Routes>
        <Route path="/registration" element={<Registration/>}/>
        <Route path="/invite-accept" element={<InviteAcceptPage/>}/>
        <Route path="/login" element={<Login/>}/>

        <Route element={<MainLayout />}>

          <Route path={ROUTE_ACCESS.dashboard.path} element={<DashBoard />} />
          {guardedRoute(ROUTE_ACCESS.children, <ChildProfilePage />)}
          {guardedRoute(ROUTE_ACCESS.matches, <Matches />)}
          {guardedRoute(ROUTE_ACCESS.matchAnalyzer, <MatchAnalyzer />)}
          {guardedRoute(ROUTE_ACCESS.clipViewer, <ClipViewer />)}
          {guardedRoute(ROUTE_ACCESS.user, <UserPage />)}
          {guardedRoute(ROUTE_ACCESS.travel, <Travel />)}
          {guardedRoute(ROUTE_ACCESS.homework, <Homework />)}
          {guardedRoute(ROUTE_ACCESS.homeworkAssignment, <AssignmentPage />)}
          {guardedRoute(ROUTE_ACCESS.homeworkNew, <HomeworkEditor />)}
          {guardedRoute(ROUTE_ACCESS.homeworkDetail, <HomeworkDetail />)}
          {guardedRoute(ROUTE_ACCESS.homeworkEdit, <HomeworkEditor />)}
          {guardedRoute(ROUTE_ACCESS.clubs, <Clubs />)}
          {guardedRoute(ROUTE_ACCESS.teams, <Teams />)}
          {guardedRoute(ROUTE_ACCESS.chat, <Chat />)}
          {guardedRoute(ROUTE_ACCESS.cups, <Cups />)}
          {guardedRoute(ROUTE_ACCESS.cupDetail, <CupDetailPage />)}
          {guardedRoute(ROUTE_ACCESS.admin, <AdminPage />)}
        </Route>

        <Route path="*" element={<Navigate to={ROUTE_ACCESS.dashboard.path} replace />} />
      </Routes>
    </BrowserRouter>
    </ErrorBoundary>
  );
}
