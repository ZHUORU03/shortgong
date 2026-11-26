package com.campusmarket.app.module.ai;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.api.Result;
import com.campusmarket.common.exception.BizException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 发布助手（AI01~AI03）。全需登录。
 */
@Tag(name = "AI 发布助手", description = "图生文建议、价格参考、额度")
@RestController
@RequestMapping("/ai")
public class AiController {

    private final AiService aiService;

    public AiController(AiService aiService) {
        this.aiService = aiService;
    }

    public record SuggestBody(@NotBlank String imageUrl, Integer categoryId,
                              String titleDraft, String categoryName) {
    }

    @Operation(summary = "AI01 图生文建议", description = "失败/超时降级规则模板，任何情况不阻断发布")
    @PostMapping("/publish-suggest")
    public Result<AiVO.SuggestResult> suggest(@CurrentUser AuthPrincipal principal,
                                              @jakarta.validation.Valid @RequestBody SuggestBody body) {
        if (principal.schoolId() == null) {
            throw new BizException(ErrorCode.SCHOOL_NOT_SELECTED);
        }
        return Result.ok(aiService.publishSuggest(principal.uid(), body.imageUrl(),
                body.categoryId(), body.categoryName(), body.titleDraft()));
    }

    @Operation(summary = "AI02 价格参考", description = "同校同分类近 90 天成交统计；样本不足不编造")
    @GetMapping("/price-reference")
    public Result<AiVO.PriceResult> priceReference(@CurrentUser AuthPrincipal principal,
                                                   @RequestParam("categoryId") int categoryId,
                                                   @RequestParam(value = "kw", required = false) String kw) {
        Integer schoolId = principal.schoolId();
        if (schoolId == null) {
            throw new BizException(ErrorCode.SCHOOL_NOT_SELECTED);
        }
        return Result.ok(aiService.priceReference(schoolId, categoryId, kw));
    }

    @Operation(summary = "AI03 额度", description = "enabled=false 时前端隐藏入口")
    @GetMapping("/quota")
    public Result<AiVO.QuotaResult> quota(@CurrentUser AuthPrincipal principal) {
        return Result.ok(aiService.quota(principal.uid()));
    }
}
