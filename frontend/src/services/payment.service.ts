import axiosClient from "@/lib/axios-client";
import type { Payment, PaymentListResponse } from "@/features/payments/types/payment.type";

export async function getPayments(): Promise<Payment[]> {
  const { data } = await axiosClient.get<PaymentListResponse>("/payments");
  return data.data;
}

export async function confirmCashFare(rideSessionId: number): Promise<Payment | null> {
  const { data: debt } = await axiosClient.get<{ remainingFee: number }>(
    `/payments/ride-sessions/${rideSessionId}/debt`,
  );
  if (debt.remainingFee <= 0) return null;

  const { data } = await axiosClient.post<Payment>("/payments", {
    rideSessionId,
    amount: debt.remainingFee,
    paymentMethod: "Cash",
    feeType: "RIDE_FEE",
  }, {
    headers: { "Idempotency-Key": `ride-${rideSessionId}-cash-${debt.remainingFee}` },
  });
  return data;
}
