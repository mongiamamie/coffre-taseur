package io.github.isaacbentura.coffretaseur;

import java.time.LocalDate;

/** Calcul du rappel : 3 mois avant l'expiration. N'utilise pas Android : testé par tests/CoffreTest.java. */
final class Due {
    static final int MONTHS = 3;

    private Due() {}

    static boolean reached(String expiry, LocalDate today) {
        return !today.isBefore(LocalDate.parse(expiry).minusMonths(MONTHS));
    }

    /** Le téléphone a pu rester éteint : au-delà de quelques jours de retard, « dans 3 mois » serait faux. */
    static boolean onTime(String expiry, LocalDate today) {
        return !today.isAfter(LocalDate.parse(expiry).minusMonths(MONTHS).plusDays(4));
    }
}
