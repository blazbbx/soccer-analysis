import { Navigate, Outlet } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { useView } from '../../context/ViewContext';
import { Box, CircularProgress } from '@mui/material';
import { type Role } from '../../types/roles';
import { ROUTE_ACCESS } from '../../constants/routeAccess';

interface ViewRouteProps {
  allowedViews: readonly Role[];
}

export const ViewRoute = ({ allowedViews }: ViewRouteProps) => {
  const { user, isLoading } = useAuth();
  const { activeView } = useView();

  if (isLoading) {
    return (
      <Box sx={{ display: 'flex', justifyContent: 'center', alignItems: 'center', height: '100vh' }}>
        <CircularProgress />
      </Box>
    );
  }

  if (!user) {
    return <Navigate to="/login" replace />;
  }

  if (!activeView || !allowedViews.includes(activeView)) {
    return <Navigate to={ROUTE_ACCESS.dashboard.path} replace />;
  }

  return <Outlet />;
};
