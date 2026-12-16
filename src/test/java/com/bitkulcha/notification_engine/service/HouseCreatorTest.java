package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.InstallationStatusEnum;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static com.bitkulcha.notification_engine.HouseFixtures.ADDRESS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HouseCreatorTest {

    @Mock
    private HouseRepository houseRepository;

    @Mock
    private ApplicationEventPublisher events;

    @InjectMocks
    private HouseCreator houseCreator;

    @Test
    void create_makesTheOwner_storesTheAddress_andAnnouncesTheHouse() {
        UserEntity alice = new UserEntity();
        alice.setName("Alice");
        alice.setSurname("Smith");
        alice.setEmail("alice@example.com");
        when(houseRepository.save(any(HouseEntity.class))).then(returnsFirstArg());

        HouseModel house = houseCreator.create(alice, "  Greenwood Manor ", ADDRESS, " 082 555 1234 ");

        assertThat(house.getName()).isEqualTo("Greenwood Manor");
        assertThat(house.getOwners()).extracting(UserModel::getId).containsExactly(alice.getId());
        assertThat(house.getAddress()).contains(ADDRESS);
        assertThat(house.getInstallationStatus()).isEqualTo(InstallationStatusEnum.REQUESTED);
        assertThat(alice.getCell()).isEqualTo("082 555 1234");
        verify(events).publishEvent(new HouseCreatedEvent(house.getId()));
    }
}
