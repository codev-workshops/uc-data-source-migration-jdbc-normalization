package com.workshop.loanservice.regression;

import java.util.ArrayList;
import java.util.List;

/** The 20 golden API cases (proposal section 7.3). */
public final class ApiCaseCatalog {

    static final List<String> LOAN_IDS = List.of(
            "LN-2019-00142", "LN-2020-00398", "LN-2018-00089", "LN-2021-00567", "LN-2017-00034");
    static final List<String> BORROWER_IDS = List.of(
            "B-10001", "B-10002", "B-10003", "B-10004", "B-10005");
    static final String UNKNOWN_LOAN = "LN-DOES-NOT-EXIST";
    static final String UNKNOWN_BORROWER = "B-DOES-NOT-EXIST";

    private ApiCaseCatalog() {
    }

    public static List<ApiCase> all() {
        List<ApiCase> cases = new ArrayList<>();
        cases.add(new ApiCase("loans-list", "/api/loans"));
        LOAN_IDS.forEach(id -> cases.add(new ApiCase("loan-" + id, "/api/loans/" + id)));
        cases.add(new ApiCase("loan-unknown", "/api/loans/" + UNKNOWN_LOAN));
        cases.add(new ApiCase("borrowers-list", "/api/borrowers"));
        BORROWER_IDS.forEach(id -> cases.add(new ApiCase("borrower-" + id, "/api/borrowers/" + id)));
        cases.add(new ApiCase("borrower-unknown", "/api/borrowers/" + UNKNOWN_BORROWER));
        LOAN_IDS.forEach(id -> cases.add(new ApiCase("payments-" + id, "/api/loans/" + id + "/payments")));
        cases.add(new ApiCase("payments-unknown-loan", "/api/loans/" + UNKNOWN_LOAN + "/payments"));
        return List.copyOf(cases);
    }
}
