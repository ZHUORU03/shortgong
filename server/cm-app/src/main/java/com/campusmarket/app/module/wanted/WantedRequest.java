package com.campusmarket.app.module.wanted;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 求购请求体。
 *
 * <p>{@code budgetMin}/{@code budgetMax} 用 {@code String} 收、Service 转 {@code BigDecimal}：
 * 金额校验（≥0.10、max≥min）是跨字段规则，放 Service 里判断，错误码还能带明确文案。
 */
public final class WantedRequest {

    private WantedRequest() {
    }

    /**
     * W03 发布求购。
     *
     * <p>{@code contact} 至少一项（手机号/微信/QQ），空对象在 Service 判 {@code 4005}。
     */
    public record Publish(@NotBlank(message = "请填写标题") @Size(min = 2, max = 40, message = "标题需 2-40 字")
                          String title,
                          @NotBlank(message = "请选择分类") String categoryId,
                          String budgetMin,
                          @NotBlank(message = "请填写预算上限") String budgetMax,
                          String condLevel,
                          @NotBlank(message = "请选择交付方式") String deliveryType,
                          @Size(max = 200, message = "补充说明不能超过 200 字") String description,
                          String phone,
                          String wechat,
                          String qq) {
    }

    /** W06 关闭求购 */
    public record Close(@Size(max = 100, message = "原因不能超过 100 字") String reason) {
    }
}
