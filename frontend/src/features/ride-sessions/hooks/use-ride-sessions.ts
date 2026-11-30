import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import toast from "react-hot-toast";
import type { SessionFilterParams } from "@/features/ride-sessions/types/ride-session.type";
import { sessionService } from "@/services/ride-session.service";
import { confirmCashFare } from "@/services/payment.service";

export function useSessionsList(filters?: SessionFilterParams, refetchInterval = 5000) {
  return useQuery({
    queryKey: ["sessions", "list", filters],
    queryFn: () => sessionService.getSessions(filters),
    refetchInterval,
  });
}

export function useConfirmCashFare() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: confirmCashFare,
    onSuccess: (payment) => {
      queryClient.invalidateQueries({ queryKey: ["sessions"] });
      queryClient.invalidateQueries({ queryKey: ["reports"] });
      toast.success(payment ? "Đã ghi nhận khoản thu tiền mặt." : "Chuyến đi đã hết công nợ.");
    },
    onError: (error: unknown) => {
      const msg = (error as { response?: { data?: { message?: string } } })?.response?.data?.message;
      toast.error(msg || "Không thể ghi nhận khoản thu tiền mặt.");
    },
  });
}
