package dev.offlinecbdc;

import java.util.Objects;
import java.util.UUID;

/**
 * Contract for a future approved single-merchant pilot. There is deliberately no
 * Spring bean, HTTP endpoint, cash-out operation or conversion from test orders.
 * Only the issuer may supply an account reference and authoritative outcome.
 */
interface WalletIssuer {
    enum State { UNKNOWN, RESERVED, REDEEMED, RELEASED, REJECTED_FINAL }

    record Purchase(UUID id,UUID merchant,String issuerAccount,long paise) {
        public Purchase {
            Objects.requireNonNull(id);
            Objects.requireNonNull(merchant);
            if (issuerAccount==null || issuerAccount.isBlank() || paise<1)
                throw new IllegalArgumentException("INVALID_ISSUER_PURCHASE");
        }
    }
    record Evidence(Purchase purchase,String issuerReference,State state) {
        public Evidence {
            Objects.requireNonNull(purchase);
            Objects.requireNonNull(state);
            if (state!=State.UNKNOWN && (issuerReference==null || issuerReference.isBlank()))
                throw new IllegalArgumentException("MISSING_ISSUER_REFERENCE");
        }
    }

    // Implementations must deduplicate by purchase ID and check issuer authorization.
    Evidence reserve(Purchase purchase);
    Evidence lookup(Purchase purchase);
    Evidence redeem(Purchase purchase,String reservation);
    Evidence release(Purchase purchase,String reservation);

    record Pilot(UUID merchant,long approvedLimitPaise) {
        public Pilot {
            Objects.requireNonNull(merchant);
            if (approvedLimitPaise<1) throw new IllegalArgumentException("INVALID_LIMIT");
        }
        Purchase validate(Purchase request) {
            if (!merchant.equals(request.merchant()) || request.paise()>approvedLimitPaise)
                throw new IllegalArgumentException("OUTSIDE_PILOT");
            return request;
        }
        State match(Purchase request,Evidence response) {
            if (!validate(request).equals(response.purchase())) throw new IllegalArgumentException("ISSUER_MISMATCH");
            return response.state();
        }
    }
}
