/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

/** Sort only recognizable monthly compensation, using the normalized lower bound in CNY. */
final class JobSalaryOrder {

    private static final String NORMALIZED = "LOWER(REGEXP_REPLACE(salary, '[[:space:],，]', ''))";
    private static final String NUMBER = "[0-9]{1,7}([.][0-9]{1,2})?";
    private static final String UNIT = "(k|千|万|元)";
    private static final String MONTH = "(/月|每月)?";
    private static final String AMOUNT = NUMBER + UNIT + "?";
    private static final String MONTHLY = "^" + AMOUNT + "([–—~～至-]" + AMOUNT + ")?" + MONTH + "$";

    private static final String FIRST_AMOUNT_WITH_UNIT =
            "REGEXP_SUBSTR(" + NORMALIZED + ", '^" + NUMBER + UNIT + "')";
    private static final String LAST_UNIT =
            "REGEXP_SUBSTR(" + NORMALIZED + ", '" + UNIT + MONTH + "$')";
    private static final String CNY_FACTOR =
            "CASE REGEXP_SUBSTR(COALESCE(" + FIRST_AMOUNT_WITH_UNIT + "," + LAST_UNIT + "), '" + UNIT + "')" +
                    " WHEN 'k' THEN 1000 WHEN '千' THEN 1000 WHEN '万' THEN 10000 ELSE 1 END";
    static final String LOWER_BOUND =
            "CASE WHEN " + NORMALIZED + " REGEXP '" + MONTHLY + "'" +
                    " THEN CAST(CONVERT(REGEXP_SUBSTR(" + NORMALIZED + ", '^" + NUMBER +
                    "') USING utf8mb4) AS DECIMAL(10,2)) * (" + CNY_FACTOR + ") END";

    private JobSalaryOrder() { }

    static String orderBy(boolean ascending) {
        // Unknown amounts sort last in both directions. IDs break ties across pages.
        return "ORDER BY COALESCE(" + LOWER_BOUND + (ascending ? ",100000000000) ASC" : ",-1) DESC") +
                ", id ASC";
    }
}
