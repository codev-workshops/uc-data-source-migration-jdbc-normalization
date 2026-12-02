package com.workshop.loanservice.regression;

import java.nio.charset.StandardCharsets;
import java.util.SortedMap;

/** A response as received: status, stable headers (lower-case names) and the raw body. */
public record ApiResponse(int status, SortedMap<String, String> headers, byte[] body) {

    public String bodyText() {
        return new String(body, StandardCharsets.UTF_8);
    }

    public String contentType() {
        return headers.get("content-type");
    }
}
