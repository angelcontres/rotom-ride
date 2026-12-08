from datetime import datetime

from pydantic import BaseModel, ConfigDict, Field

from app.models.wallet import StudentWallet


class WalletResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    student_id: str = Field(alias="studentId")
    display_name: str = Field(alias="displayName")
    balance_cents: int = Field(alias="balanceCents")
    updated_at: datetime = Field(alias="updatedAt")

    @classmethod
    def from_wallet(cls, wallet: StudentWallet) -> "WalletResponse":
        return cls(
            student_id=wallet.student_id,
            display_name=wallet.display_name,
            balance_cents=wallet.balance_cents,
            updated_at=wallet.updated_at,
        )
