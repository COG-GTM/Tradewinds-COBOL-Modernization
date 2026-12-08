package com.kestrelbank.core.screen;

/**
 * VALIDATE-AMOUNT of BNK1CRA / BNK1TFN: the free-form amount field (AMT, 13 chars) checked
 * exactly as the COBOL does, including its quirks (the decimal-places re-count starts after the
 * point, so it only fires when a second point follows; BNK1CRA's embedded-spaces message loses
 * its last word to {@code DELIMITED BY SPACES}).
 */
record AmountInput(String message, double value, boolean clearMessage) {

    static final String NOT_NUMERIC = "The Amount entered must be numeric.";
    static final String POSITIVE = "Please supply a positive amount.";

    /** {@code transfer}: BNK1TFN rules (amount must be positive, '-' rejected). */
    static AmountInput validate(BmsMap map, boolean transfer) {
        int length = map.length("AMT");
        String amt = map.get("AMT");
        if (length == 0) {
            return new AmountInput(NOT_NUMERIC, 0, false);
        }
        String keyed = amt.substring(0, length);
        if (Cobol.numeric(keyed)) {
            double v = Cobol.numval(keyed).doubleValue();
            return transfer && v <= 0 ? new AmountInput(POSITIVE, 0, false) : new AmountInput(null, v, false);
        }
        int lead = 0;
        while (lead < length && keyed.charAt(lead) == ' ') {
            lead++;
        }
        if (lead == length) {
            return new AmountInput(NOT_NUMERIC, 0, false);
        }
        String unstr = Cobol.alpha(amt.substring(lead), 13);
        int len = length - lead;
        while (len > 0 && unstr.charAt(len - 1) == ' ') {
            len--;
        }
        String value = unstr.substring(0, len);
        int total = Cobol.tally(value, "0123456789.");
        if (transfer && Cobol.tally(value, "-") > 0) {
            return new AmountInput(POSITIVE, 0, false);
        }
        if (Cobol.tally(value, " ") > 0) {
            return new AmountInput(transfer ? "Please supply a numeric amount without embedded  spaces."
                    : "Please supply a numeric amount without embedded", 0, false);
        }
        if (total < len) {
            return new AmountInput("Please supply a numeric amount.", 0, false);
        }
        int points = Cobol.tally(value, ".");
        if (points > 1) {
            return new AmountInput("Use one decimal point for amount only.", 0, false);
        }
        int point = value.indexOf('.');
        if (points == 1 && len - point - 1 > 2) {
            int from = point + 1;
            String region = unstr.substring(from, Math.min(unstr.length(), from + len));
            int afterPoint = region.indexOf('.');
            if (afterPoint >= 0 && Cobol.tally(region.substring(afterPoint + 1), "0123456789") > 2) {
                return new AmountInput("Only up to two decimal places are supported.", 0, false);
            }
        }
        double v = Cobol.numval(value).doubleValue();
        if (v == 0) {
            return new AmountInput("Please supply a non-zero amount.", 0, false);
        }
        return new AmountInput(null, v, true);
    }
}
