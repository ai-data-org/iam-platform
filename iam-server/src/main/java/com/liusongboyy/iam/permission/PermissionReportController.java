package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.app.AppInputs;
import com.liusongboyy.iam.common.Result;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 权限上报：应用启动时调。
 *
 * <h2>鉴权</h2>
 *
 * <p>走 {@code /iam/permissions/**} 前缀的客户端凭证闸门
 * （{@link com.liusongboyy.iam.serviceauth.ClientCredentialInterceptor}），
 * scope 是 {@code iam.permission.report}。
 *
 * <p><b>不给 {@code iam.principal}</b>：那个能读全量用户目录，
 * 而上报只需要写自己的权限清单。与阶段 0 给渠道 {@code iam.identity}
 * 同一个思路——按用途分 scope，不共用一个大的。
 *
 * <h2>{@code appCode} 从路径取</h2>
 *
 * <p>不在 body 里重复。两处都写会出现"body 说是 a、路径说是 b"的歧义，
 * 那时信谁都是猜。
 */
@RestController
public class PermissionReportController {

    private final PermissionReportingService service;

    public PermissionReportController(PermissionReportingService service) {
        this.service = service;
    }

    @PostMapping("/iam/permissions/{appCode}/report")
    public Result<PermissionReportingService.ReportResult> report(
            @PathVariable String appCode,
            @RequestBody AppInputs.PermissionReport input) {
        return Result.success(service.report(appCode, input));
    }
}
