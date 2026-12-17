package com.ikonicit.resource.tracker.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** One page of a channel's candidates, optionally for a single stage. total matches ChannelSummaryDTO. */
@Data
@NoArgsConstructor
public class ChannelPageDTO {
    private String channel;
    private String status;                  // null = every stage
    private long total;                     // rows matching channel + status, across all pages
    private int page;
    private int size;
    private List<ChannelPersonDTO> items;
}
