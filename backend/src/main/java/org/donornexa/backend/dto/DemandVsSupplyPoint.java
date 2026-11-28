package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;

public record DemandVsSupplyPoint(
        BloodGroup bloodGroup,
        long demandUnits,
        long supplyUnits) {
}
