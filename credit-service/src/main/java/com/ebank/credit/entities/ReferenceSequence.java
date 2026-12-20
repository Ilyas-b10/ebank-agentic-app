package com.ebank.credit.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** Compteur de references par annee (CR-<annee>-<numero>). */
@Entity
public class ReferenceSequence {

    @Id
    @Column(name = "seq_year")
    private Integer year;

    private long lastValue;

    protected ReferenceSequence() {
    }

    public ReferenceSequence(Integer year) {
        this.year = year;
        this.lastValue = 0;
    }

    public long next() {
        return ++lastValue;
    }

    public Integer getYear() { return year; }
    public long getLastValue() { return lastValue; }
}
