package com.workshop.loanservice.regression;

public record ApiCase(String name, String path) {

    @Override
    public String toString() {
        return name;
    }
}
