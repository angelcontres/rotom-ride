import { httpClient } from "./httpClient";
import type { WalletResponse } from "./types";

/** GET /api/v1/wallets/{studentId} vía api-gateway -> contributions-service (Python). */
export function getWallet(studentId: string): Promise<WalletResponse> {
  return httpClient.get<WalletResponse>(
    `/api/v1/wallets/${encodeURIComponent(studentId)}`,
  );
}
