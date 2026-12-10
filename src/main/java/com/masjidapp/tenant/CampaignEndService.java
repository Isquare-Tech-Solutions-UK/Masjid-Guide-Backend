package com.masjidapp.tenant;

import com.masjidapp.entity.CampaignStatus;
import com.masjidapp.repository.CampaignRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** Completes the current masjid's live campaigns whose end date is before today. */
@Service
@RequiredArgsConstructor
public class CampaignEndService {

    private final CampaignRepository campaignRepository;

    @Transactional
    public int completeEnded(LocalDate today) {
        return campaignRepository.completeEndedBefore(List.of(CampaignStatus.active, CampaignStatus.paused), today,
                CampaignStatus.completed);
    }
}
