import { useParams } from "react-router-dom";
import { Alert, Box, CircularProgress, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import type { AxiosError } from "axios";
import { MatchAnalyzerEditor } from "./MatchAnalyzerEditor/MatchAnalyzerEditor";
import { useGetMatch } from "../../api/generated/match-controller/match-controller";
import { type MatchResponse } from "../../api/generated/model/matchResponse";
import { LabelsProvider } from "../../context/LabelsContext";
import { RecordingProvider } from "../../context/RecordingContext";
import { ViewModeProvider } from "../../context/ViewModeContext";
import { AnnotationProvider } from "../../annotation/AnnotationProvider";
import { PlayerProvider } from "../../player/PlayerProvider";
import { MatchCupChips } from "../cups/MatchCupChips";

export const MatchAnalyzer = () => {
  const { id } = useParams<{ id: string }>();
  const { t } = useTranslation();

  const { data: axiosResponse, isLoading, isError, error } = useGetMatch(id ?? "", {
    query: {
      enabled: !!id,
    },
  });

  const matchData = axiosResponse as unknown as MatchResponse | undefined;
  const errorStatus = (error as AxiosError | undefined)?.response?.status;

  const isProcessingOnBackend =
    matchData?.encodingStatus &&
    matchData.encodingStatus !== "COMPLETED" &&
    matchData.encodingStatus !== "FAILED";
  const isFailed = matchData?.encodingStatus === "FAILED";
  const isVideoReady =
    matchData?.encodingStatus === "COMPLETED" && matchData?.hlsManifestUrl;

  if (isLoading && !matchData) {
    return (
      <Box sx={{ display: "flex", justifyContent: "center", mt: 10 }}>
        <CircularProgress />
      </Box>
    );
  }

  if (isError || !matchData) {
    return (
      <Box sx={{ p: 4, maxWidth: 640, mx: "auto" }}>
        <Alert severity={errorStatus === 403 ? "warning" : "error"}>
          {errorStatus === 403 ? t("errors.forbidden") : t("matches.not-found")}
        </Alert>
      </Box>
    );
  }

  return (
    <Box
      sx={{ p: 0, height: "100vh", display: "flex", flexDirection: "column" }}
    >
      <MatchCupChips matchId={id ?? ""} />

      {isProcessingOnBackend && (
        <Box
          sx={{
            display: "flex",
            alignItems: "center",
            gap: 2,
            p: 2,
            bgcolor: "info.light",
            borderRadius: 1,
          }}
        >
          <CircularProgress size={24} />
          <Typography variant="body1">
            {t('matches.processing')}
          </Typography>
        </Box>
      )}

      {isFailed && (
        <Box sx={{ p: 2, bgcolor: "error.light", borderRadius: 1 }}>
          <Typography variant="body1" color="error.dark" fontWeight="bold">
            {t('matches.processing-failed')}
          </Typography>
        </Box>
      )}

      {/* Match Analyzer Editor */}
      {isVideoReady && (
        <Box
          sx={{
            flexGrow: 1,
            display: "flex",
            flexDirection: "column",
            minHeight: 0,
          }}
        >
          <PlayerProvider>
            <LabelsProvider>
              <ViewModeProvider>
                <AnnotationProvider>
                  <RecordingProvider>
                    <MatchAnalyzerEditor matchData={matchData} />
                  </RecordingProvider>
                </AnnotationProvider>
              </ViewModeProvider>
            </LabelsProvider>
          </PlayerProvider>
        </Box>
      )}
    </Box>
  );
};
