package com.workshop.loanservice.entity.modern;

public enum PropertyType implements DisplayNamed {
    SINGLE_FAMILY("Single Family Residence"),
    CONDOMINIUM("Condominium"),
    MULTI_FAMILY("Multi-Family Residence"),
    TOWNHOUSE("Townhouse");

    private final String displayName;

    PropertyType(String displayName) {
        this.displayName = displayName;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }
}
