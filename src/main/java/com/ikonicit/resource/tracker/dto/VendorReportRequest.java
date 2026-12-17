package com.ikonicit.resource.tracker.dto;

import java.util.List;

/**
 * What the Download report popup sends.
 * vendors  : vendor keys "name|organization|email" (trimmed, lower-case); empty = all vendors
 * statuses : empty = all statuses
 * review   : ALL | REVIEWED | NOT_REVIEWED
 */
public record VendorReportRequest(
        List<String> vendors,
        List<String> statuses,
        String review,
        Boolean includeAllSheet) {
}