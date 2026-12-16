package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.BillingPlanModel;
import com.bitkulcha.notification_engine.domain.model.BillingPlanModelImmtbl;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.exception.BillingNotFoundException;
import com.bitkulcha.notification_engine.repository.BillingPlanRepository;
import com.bitkulcha.notification_engine.repository.entity.BillingPlanEntity;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** The named plans a house can be billed on. A plan's new price applies from the next invoice. */
@Service
public class BillingPlanService {

    private static final Sort BY_NAME = Sort.by("name");

    private final BillingPlanRepository planRepository;

    public BillingPlanService(BillingPlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @Transactional(readOnly = true)
    public List<BillingPlanModel> listPlans() {
        return planRepository.findAll(BY_NAME).stream().map(BillingPlanService::toModel).toList();
    }

    @Transactional
    public BillingPlanModel createPlan(String name, long monthlyAmountCents) {
        String trimmed = name.strip();
        if (planRepository.existsByNameIgnoreCase(trimmed)) {
            throw new BillingConflictException("A plan with that name already exists");
        }
        BillingPlanEntity plan = new BillingPlanEntity();
        plan.setName(trimmed);
        plan.setMonthlyAmountCents(monthlyAmountCents);
        return toModel(planRepository.save(plan));
    }

    /** An inactive plan can't be given to new accounts; accounts already on it keep being billed. */
    @Transactional
    public BillingPlanModel updatePlan(UUID planId, String name, long monthlyAmountCents, boolean active) {
        BillingPlanEntity plan = planRepository.findById(planId)
                .orElseThrow(() -> new BillingNotFoundException("No such plan"));
        String trimmed = name.strip();
        if (planRepository.existsByNameIgnoreCaseAndIdNot(trimmed, planId)) {
            throw new BillingConflictException("A plan with that name already exists");
        }
        plan.setName(trimmed);
        plan.setMonthlyAmountCents(monthlyAmountCents);
        plan.setActive(active);
        return toModel(plan);
    }

    static BillingPlanModel toModel(BillingPlanEntity plan) {
        return BillingPlanModelImmtbl.builder()
                .id(plan.getId())
                .name(plan.getName())
                .monthlyAmountCents(plan.getMonthlyAmountCents())
                .isActive(plan.isActive())
                .build();
    }
}
