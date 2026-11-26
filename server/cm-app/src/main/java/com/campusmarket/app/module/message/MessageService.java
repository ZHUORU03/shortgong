package com.campusmarket.app.module.message;

import com.campusmarket.app.web.cursor.CursorCodec;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站内消息：列表、未读数、单条已读、全部已读（M01~M04）。
 *
 * <p>消息是「只读 + 标记已读」的简单域，没有状态机、没有资金、没有并发 CAS 之争——
 * 唯一要守住的是「数据边界」：任何读/写都带 {@code user_id}，绝不跨用户。
 */
@Service
public class MessageService {

    private static final Logger log = LoggerFactory.getLogger(MessageService.class);

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;
    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MessageMapper messageMapper;
    private final MessageTargetResolver targetResolver;
    private final CursorCodec cursorCodec;

    public MessageService(MessageMapper messageMapper,
                          MessageTargetResolver targetResolver,
                          CursorCodec cursorCodec) {
        this.messageMapper = messageMapper;
        this.targetResolver = targetResolver;
        this.cursorCodec = cursorCodec;
    }

    // ---------------------------------------------------------------- M01 列表

    /**
     * 消息列表，游标分页，type 过滤（空=全部）。
     */
    public MessageVO.Page page(Long uid, String typeParam, String cursor, Integer limit) {
        Integer type = typeParam == null ? null : MessageEnums.parseType(typeParam).code();
        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);

        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            Map<String, String> payload = cursorCodec.decode(cursor);
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorId(payload.get("i"));
        }

        List<MessageRow> rows = messageMapper.selectPage(uid, type, cursorTime, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<MessageRow> page = hasMore ? rows.subList(0, size) : rows;

        List<MessageVO.Item> items = new ArrayList<>(page.size());
        for (MessageRow row : page) {
            MessageEnums.Type t = MessageEnums.Type.of(row.getType());
            items.add(new MessageVO.Item(
                    String.valueOf(row.getId()),
                    t.apiName(),
                    nullToEmpty(row.getTitle()),
                    nullToEmpty(row.getContent()),
                    nullToEmpty(row.getBizType()),
                    row.getBizId() == null ? null : String.valueOf(row.getBizId()),
                    targetResolver.resolve(row.getBizType(), row.getBizId()),
                    row.getIsRead() != null && row.getIsRead() == 1,
                    row.getCreateTime()));
        }
        String nextCursor = hasMore && !page.isEmpty() ? encodeCursor(page.get(page.size() - 1)) : null;
        return new MessageVO.Page(items, nextCursor, hasMore);
    }

    // ---------------------------------------------------------------- M02 未读数

    /**
     * 未读数：总数 + 按类型分组。
     */
    public MessageVO.UnreadCount unreadCount(Long uid) {
        int total = messageMapper.countUnread(uid);
        Map<String, Integer> byType = new LinkedHashMap<>();
        for (UnreadByTypeRow row : messageMapper.countUnreadByType(uid)) {
            byType.put(MessageEnums.Type.of(row.getType()).apiName(),
                    row.getCnt() == null ? 0 : row.getCnt());
        }
        return new MessageVO.UnreadCount(total, byType);
    }

    // ---------------------------------------------------------------- M03 单条已读

    /**
     * 单条已读。返回最新未读总数（省一次请求）。
     *
     * <p>先校验归属（区分「不存在」与「别人的消息」，避免泄露存在性），再 CAS 标记。
     */
    public MessageVO.ReadResult markRead(Long uid, Long id) {
        if (messageMapper.selectOwnedId(id, uid) == null) {
            throw new BizException(ErrorCode.MESSAGE_NOT_FOUND);
        }
        messageMapper.markRead(id, uid);
        return new MessageVO.ReadResult(messageMapper.countUnread(uid));
    }

    // ---------------------------------------------------------------- M04 全部已读

    /**
     * 全部已读（可选按 type）。
     */
    public MessageVO.ReadResult markAllRead(Long uid, String typeParam) {
        Integer type = typeParam == null ? null : MessageEnums.parseType(typeParam).code();
        messageMapper.markAllRead(uid, type);
        return new MessageVO.ReadResult(messageMapper.countUnread(uid));
    }

    // ---------------------------------------------------------------- 内部

    private String encodeCursor(MessageRow last) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("t", last.getCreateTime() == null ? "" : last.getCreateTime().format(CURSOR_TIME));
        payload.put("i", last.getId() == null ? "0" : String.valueOf(last.getId()));
        return cursorCodec.encode(payload);
    }

    private static LocalDateTime parseCursorTime(String value) {
        if (value == null || value.isBlank()) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
        try {
            return LocalDateTime.parse(value, CURSOR_TIME);
        } catch (RuntimeException e) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
    }

    private static Long parseCursorId(String value) {
        try {
            return value == null ? 0L : Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
