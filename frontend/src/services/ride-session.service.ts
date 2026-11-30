import axiosClient from "@/lib/axios-client";
import type {
  SessionFilterParams,
  SessionListResponse,
} from "@/features/ride-sessions/types/ride-session.type";

const SESSION_API = "/ride-sessions";

export const sessionService = {
  getSessions: async (params?: SessionFilterParams): Promise<SessionListResponse> => {
    const { data } = await axiosClient.get<SessionListResponse>(SESSION_API, { params });
    return data;
  },

  getUserSessions: async (userId: number): Promise<SessionListResponse> => {
    const { data } = await axiosClient.get<SessionListResponse>(
      `${SESSION_API}/users/${userId}/sessions`,
    );
    return data;
  },

};
