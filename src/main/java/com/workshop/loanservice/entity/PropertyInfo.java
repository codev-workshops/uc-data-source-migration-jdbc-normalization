package com.workshop.loanservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;

@Embeddable
public class PropertyInfo {

    @Column(name = "property_address", length = 100)
    private String address;

    @Column(name = "property_city", length = 50)
    private String city;

    @Column(name = "property_state", length = 2)
    private String state;

    @Column(name = "property_zip", length = 10)
    private String zip;

    @Column(name = "property_type", length = 30)
    private String type;

    @Column(name = "appraised_value", precision = 12, scale = 2)
    private BigDecimal appraisedValue;

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getZip() { return zip; }
    public void setZip(String zip) { this.zip = zip; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public BigDecimal getAppraisedValue() { return appraisedValue; }
    public void setAppraisedValue(BigDecimal appraisedValue) { this.appraisedValue = appraisedValue; }
}
