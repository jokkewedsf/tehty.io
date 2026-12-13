package com.erp.backend.integrations;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes transfer log rows in their own transaction, so a failed transfer stays in the log after its rollback. */
@Component
public class TransferLog {

    private final IntegrationTransferRepository transfers;

    public TransferLog(IntegrationTransferRepository transfers) {
        this.transfers = transfers;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(IntegrationRows.Transfer transfer) {
        transfers.save(transfer);
    }
}
