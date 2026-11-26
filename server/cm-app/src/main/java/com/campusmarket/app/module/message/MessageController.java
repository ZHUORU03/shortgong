package com.campusmarket.app.module.message;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内消息接口（M01~M04）。
 *
 * <p>全需登录。消息是个人数据，不存在免鉴权场景。
 */
@Tag(name = "消息", description = "消息列表、未读数、单条已读、全部已读")
@RestController
@RequestMapping("/messages")
public class MessageController {

    private final MessageService messageService;

    public MessageController(MessageService messageService) {
        this.messageService = messageService;
    }

    @Operation(summary = "消息列表", description = "游标分页；type 空=全部")
    @GetMapping
    public Result<MessageVO.Page> page(@CurrentUser AuthPrincipal principal,
                                       @RequestParam(value = "type", required = false) String type,
                                       @RequestParam(value = "cursor", required = false) String cursor,
                                       @RequestParam(value = "limit", required = false) Integer limit) {
        return Result.ok(messageService.page(principal.uid(), type, cursor, limit));
    }

    @Operation(summary = "未读数", description = "总数 + 按类型分组")
    @GetMapping("/unread-count")
    public Result<MessageVO.UnreadCount> unreadCount(@CurrentUser AuthPrincipal principal) {
        return Result.ok(messageService.unreadCount(principal.uid()));
    }

    @Operation(summary = "单条已读", description = "返回最新未读总数")
    @PostMapping("/{id}/read")
    public Result<MessageVO.ReadResult> markRead(@CurrentUser AuthPrincipal principal,
                                                 @PathVariable Long id) {
        return Result.ok(messageService.markRead(principal.uid(), id));
    }

    @Operation(summary = "全部已读", description = "type 空=全部类型")
    @PostMapping("/read-all")
    public Result<MessageVO.ReadResult> markAllRead(@CurrentUser AuthPrincipal principal,
                                                    @RequestParam(value = "type", required = false) String type) {
        return Result.ok(messageService.markAllRead(principal.uid(), type));
    }
}
