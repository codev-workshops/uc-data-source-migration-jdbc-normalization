package com.workshop.loanservice.web;

import com.workshop.loanservice.controller.ApiExceptionHandler;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.web.servlet.error.DefaultErrorAttributes;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.WebRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of Spring Boot's {@code /error} fallback, used when a request fails before reaching a controller
 * (e.g. in a servlet filter). Same fields as {@link ApiExceptionHandler.ApiError}; never exception details.
 */
@Component
public class RequestIdErrorAttributes extends DefaultErrorAttributes {

    @Override
    public Map<String, Object> getErrorAttributes(WebRequest request, ErrorAttributeOptions options) {
        Map<String, Object> defaults = super.getErrorAttributes(request, ErrorAttributeOptions.defaults());
        Object status = defaults.get("status");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", defaults.get("timestamp"));
        body.put("status", status);
        body.put("error", defaults.get("error"));
        body.put("message", status instanceof Integer code && code >= 500
                ? ApiExceptionHandler.UNEXPECTED_ERROR : defaults.get("error"));
        body.put("path", defaults.get("path"));
        body.put("requestId", request.getAttribute(RequestIdFilter.ATTRIBUTE, RequestAttributes.SCOPE_REQUEST));
        return body;
    }
}
