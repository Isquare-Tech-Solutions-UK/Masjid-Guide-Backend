package com.masjidapp.plans;

import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.entity.Masjid;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** What each plan includes, for the masjid's admin pages and the public Compare plans table. */
@RestController
@RequiredArgsConstructor
@Tag(name = "Plans", description = "Free, Starter and Pro, as our team configures them in the MG Console")
public class PlanController {

    private final PlanService planService;
    private final MasjidRepository masjidRepository;

    /** The masjid's plan and its features (limits: a number, or null for unlimited). */
    public record MyPlan(String key, String name, Map<String, Object> features,
                         List<PlanService.FeatureInfo> featureInfo) {
    }

    @Operation(summary = "The signed-in masjid's plan and what it includes")
    @GetMapping("/admin/plan")
    public ResponseEntity<ApiResponse<MyPlan>> myPlan() {
        Masjid masjid = masjidRepository.findById(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
        PlanService.Plan plan = planService.plan(masjid.getPlan());
        return ResponseEntity.ok(ApiResponse.success(
                new MyPlan(plan.key(), plan.name(), plan.features(), PlanService.featureInfo())));
    }

    @Operation(summary = "Every plan and what it includes", description = "For Compare plans.")
    @GetMapping({"/admin/plans", "/public/plans"})
    public ResponseEntity<ApiResponse<PlanService.Catalogue>> plans() {
        return ResponseEntity.ok(ApiResponse.success(planService.catalogue()));
    }
}
