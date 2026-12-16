package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.InstallationStatusEnum;
import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.exception.HouseMemberConflictException;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Makes a house, whether its owner does it in the app or an admin does it for them. Every new house has an address
 * and a number a technician can call, starts as waiting for installation, and lets the owner and the team know.
 */
@Service
public class HouseCreator {

    private final HouseRepository houseRepository;
    private final ApplicationEventPublisher events;

    public HouseCreator(HouseRepository houseRepository, ApplicationEventPublisher events) {
        this.houseRepository = houseRepository;
        this.events = events;
    }

    /** Without a contact number, the owner's cell number is used; an owner without one gets this one. */
    HouseModel create(UserEntity owner, String name, AddressModel address, String contactNumber) {
        String contact = contactNumber == null || contactNumber.isBlank() ? owner.getCell() : contactNumber.strip();
        if (contact == null || contact.isBlank()) {
            throw new HouseMemberConflictException("A contact number is needed so a technician can call the owner");
        }
        if (owner.getCell() == null || owner.getCell().isBlank()) owner.setCell(contact);
        HouseEntity house = new HouseEntity();
        house.setName(name.strip());
        house.setAddress(EntityModelMapper.toEmbeddable(address));
        house.setContactNumber(contact);
        house.setInstallationStatus(InstallationStatusEnum.REQUESTED);
        house.getOwners().add(owner);
        HouseEntity saved = houseRepository.save(house);
        events.publishEvent(new HouseCreatedEvent(saved.getId()));
        return EntityModelMapper.toModel(saved);
    }
}
