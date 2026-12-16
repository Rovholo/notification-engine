package com.bitkulcha.notification_engine.controller;

import com.bitkulcha.notification_engine.api.AdminMessagesApi;
import com.bitkulcha.notification_engine.domain.enums.MessageChannelEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageTargetEnum;
import com.bitkulcha.notification_engine.domain.model.AdminMessageModel;
import com.bitkulcha.notification_engine.model.AdminMessageChannelDto;
import com.bitkulcha.notification_engine.model.AdminMessageDto;
import com.bitkulcha.notification_engine.model.AdminMessageTargetDto;
import com.bitkulcha.notification_engine.model.AdminSendMessageRequestDto;
import com.bitkulcha.notification_engine.service.AdminMessageService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@RestController
public class AdminMessageController implements AdminMessagesApi {

    private final AdminMessageService messageService;

    public AdminMessageController(AdminMessageService messageService) {
        this.messageService = messageService;
    }

    @Override
    public ResponseEntity<List<AdminMessageDto>> adminListMessages() {
        return ResponseEntity.ok(messageService.messages().stream().map(AdminMessageController::toMessage).toList());
    }

    @Override
    public ResponseEntity<AdminMessageDto> adminSendMessage(AdminSendMessageRequestDto request) {
        AdminMessageModel message = messageService.send(currentUserId(),
                MessageChannelEnum.valueOf(request.getChannel().name()),
                MessageTargetEnum.valueOf(request.getTarget().name()), request.getUserEmail(), request.getHouseId(),
                request.getTitle(), request.getBody(), request.getExpectedRecipients());
        return ResponseEntity.status(HttpStatus.CREATED).body(toMessage(message));
    }

    private static UUID currentUserId() {
        return (UUID) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private static AdminMessageDto toMessage(AdminMessageModel message) {
        return new AdminMessageDto(message.getId().toString(),
                AdminMessageChannelDto.fromValue(message.getChannel().name()),
                AdminMessageTargetDto.fromValue(message.getTarget().name()), message.getTitle(), message.getBody(),
                message.getRecipients(), message.getFailed(), message.getSentAt().atOffset(ZoneOffset.UTC))
                .targetUserId(message.getTargetUserId().map(UUID::toString).orElse(null))
                .targetHouseId(message.getTargetHouseId().map(UUID::toString).orElse(null))
                .sentBy(message.getSentBy().map(UUID::toString).orElse(null));
    }
}
