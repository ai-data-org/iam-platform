package com.liusongboyy.iam.app;

import com.liusongboyy.iam.common.Result;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 已接入的应用目录。
 *
 * <h2>为什么不需要登录</h2>
 *
 * <p>它返回**"这个平台接入了哪些系统"**——对所有人都是同一份，
 * 不含任何用户数据。登录页也要展示同一份（「已接入」那一行）。
 * 要求登录的话，登录页就永远显示不出来，而那正是新用户第一次看到
 * "这个账号能用在哪里"的地方。
 *
 * <p>这不是信息泄露面：不用它也能从登录页跳去试 {@code /app/xxx}。
 * 返回内容里没有任何凭据、用户或权限信息。
 *
 * <h2>为什么不是 {@code /iam/admin/apps}</h2>
 *
 * <p>那个是**管理**视角：要 {@code iam.apps} 权限，返回密钥状态、客户端、
 * 负责人这些运维信息。本接口回答的是"能去哪"，一条产品目录。
 *
 * <p>也不是 {@code /iam/admin/nav}：那个返回**管理页**导航，按权限码过滤。
 * 两者是不同的问题（见 {@link AppEntryService} 的说明）。
 */
@RestController
public class AppEntryController {

    private final AppEntryService entries;

    public AppEntryController(AppEntryService entries) {
        this.entries = entries;
    }

    /**
     * @return 可进入的应用。空数组是正常状态——还没接入任何应用，
     *         或者接入的应用都还没填入口地址
     */
    @GetMapping("/iam/apps")
    public ResponseEntity<Result<List<AppEntryService.AppEntry>>> apps() {
        return ResponseEntity.ok(Result.success(entries.entries()));
    }
}
