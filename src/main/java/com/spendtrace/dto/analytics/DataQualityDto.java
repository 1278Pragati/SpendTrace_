package com.spendtrace.dto.analytics;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class DataQualityDto {
    private long totalParsed;
    private long categorizedCount;
    private double categorizationCoveragePercent;
    private boolean timeDataAvailable;
    private String confidenceLevel; // HIGH, MEDIUM, LIMITED
    private String warningMessage;
}