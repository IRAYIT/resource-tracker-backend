package com.ikonicit.resource.tracker.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

/** All channels the signed-in role may see. A channel the role may not see is null. */
@Data
@NoArgsConstructor
public class ChannelsDTO {
    private ChannelSummaryDTO jobApplications;
    private ChannelSummaryDTO employeeReferrals;
    private ChannelSummaryDTO vendorCandidates;
}
