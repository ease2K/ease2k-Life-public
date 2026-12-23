package com.ease2k.life.takeout.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.config.OpenApiConfiguration;
import com.ease2k.life.takeout.constant.JwtClaimsConstant;
import com.ease2k.life.takeout.dto.EmployeeDTO;
import com.ease2k.life.takeout.dto.EmployeeLoginDTO;
import com.ease2k.life.takeout.dto.EmployeePageQueryDTO;
import com.ease2k.life.takeout.dto.EmployeePermissionsDTO;
import com.ease2k.life.takeout.dto.PasswordEditDTO;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import com.ease2k.life.takeout.properties.JwtProperties;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.EmployeeService;
import com.ease2k.life.takeout.utils.JwtUtil;
import com.ease2k.life.takeout.vo.EmployeeAccessVO;
import com.ease2k.life.takeout.vo.EmployeeCreatedVO;
import com.ease2k.life.takeout.vo.EmployeeLoginVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 员工管理
 */
@RestController
@RequestMapping("/admin/employee")
@RequiresAdminPermission(AdminPermission.ADMIN)
@Tag(name = "员工相关接口", description = "管理端员工登录与退出")
@Slf4j
    @RequiredArgsConstructor
public class EmployeeController {

    // 必需依赖由构造器统一注入。
    private final EmployeeService employeeService;
    private final JwtProperties jwtProperties;

    /**
     * 登录并签发管理端会话。
     * @param employeeLoginDTO 登录账号与密码
     * @return 登录身份和令牌
     */
    @PostMapping("/login")
    @Operation(summary = "员工登录", description = "校验员工用户名和密码，成功后返回员工信息和管理端 JWT 令牌")
    public Result<EmployeeLoginVO> login(@RequestBody EmployeeLoginDTO employeeLoginDTO) {
        // 高频操作仅在调试时记录。
        log.debug("员工登录");

        Employee employee = employeeService.login(employeeLoginDTO);

        //登录成功后，生成jwt令牌
        Map<String, Object> claims = new HashMap<>();
        claims.put(JwtClaimsConstant.EMP_ID, employee.getId());
        // Life 在登录事务内取得版本，后续禁用、改密或强制下线都会使旧版本失效。
        if (employee.getSessionVersion() != null) {
            claims.put("credentialVersion", employee.getSessionVersion());
        }
        String token = JwtUtil.createJWT(
                jwtProperties.getAdminSecretKey(),
                jwtProperties.getAdminTtl(),
                claims);

        EmployeeLoginVO employeeLoginVO = EmployeeLoginVO.builder()
                .id(employee.getId())
                .userName(employee.getUsername())
                .name(employee.getName())
                .token(token)
                .build();

        return Result.success(employeeLoginVO);
    }

    /**
     * 退出
     *
     * @return
     */
    @PostMapping("/logout")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    @Operation(summary = "员工退出", description = "校验管理端 JWT 令牌，退出成功后由客户端清除本地令牌",
            security = @SecurityRequirement(name = OpenApiConfiguration.ADMIN_TOKEN_SCHEME))
    @ApiResponse(responseCode = "200", description = "退出成功")
    @ApiResponse(responseCode = "401", description = "管理端令牌缺失、无效或已过期", content = @Content)
    public Result<String> logout() {
        return Result.success();
    }

    /**
     * 修改密码
     * @param request
     * @return
     */
    @PutMapping("/editPassword")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    @Operation(summary = "修改密码", description = "校验当前员工的旧密码并修改本人密码",
            security = @SecurityRequirement(name = OpenApiConfiguration.ADMIN_TOKEN_SCHEME))
    public Result<Void> editPassword(@RequestBody PasswordEditDTO request) {
        employeeService.editPassword(request);
        return Result.success();
    }

    /**
     * 返回本次请求重新校验的角色和可分配权限。
     * @param employee 已认证的账号
     * @return 账号授权信息
     */
    @GetMapping("/me")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    @Operation(summary = "查询当前登录员工的权限")
    public ResponseEntity<Result<EmployeeAccessVO>> currentAccess(
            @RequestAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE) Employee employee) {
        boolean owner = AdminPermission.owner(employee);
        String role = AdminPermission.platform(employee) ? "PLATFORM" : owner ? "OWNER" : "STAFF";
        EmployeeAccessVO access = new EmployeeAccessVO(owner, AdminPermission.businessPermissionsOf(employee), role, employee.isMustChange());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(access));
    }

    /**
     * 查询指定员工的业务权限，仅本店管理员可以调用。
     */
    @GetMapping("/{id}/permissions")
    @Operation(summary = "查询指定员工的权限", description = "仅本店管理员可以查询")
    public Result<List<String>> getPermissions(@PathVariable Long id) {
        return Result.success(employeeService.getPermissions(id));
    }

    /**
     * 更新指定员工的业务权限，提交空列表会清除其业务权限。
     */
    @PutMapping("/{id}/permissions")
    @Operation(summary = "设置指定员工的权限", description = "仅本店管理员可以设置，空列表表示清空普通员工权限")
    public Result<Void> updatePermissions(@PathVariable Long id, @RequestBody EmployeePermissionsDTO request) {
        employeeService.updatePermissions(id, request.permissions());
        return Result.success();
    }

    /**
     * 新增员工
     *
     * @param employeeDTO
     * @return
     */
    @PostMapping
    @Operation(summary = "新增员工", description = "创建默认无业务权限的员工，仅在创建成功时返回随机初始密码")
    public ResponseEntity<Result<EmployeeCreatedVO>> save(@RequestBody EmployeeDTO employeeDTO) {
        log.info("新增员工");
        String initialPassword = employeeService.save(employeeDTO);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(new EmployeeCreatedVO(initialPassword)));
    }

    /**
     * 员工分页查询
     *
     * @param employeePageQueryDTO
     * @return
     */
    @GetMapping("/page")
    @Operation(summary = "员工分页查询", description = "分页查询员工信息")
    public Result<PageResult> page(EmployeePageQueryDTO employeePageQueryDTO) {
        log.debug("员工分页查询");
        PageResult pageResult = employeeService.pageQuery(employeePageQueryDTO);
        return Result.success(pageResult);
    }

    /**
     * 启用或禁用员工账号
     *
     * @param status
     * @param id
     * @return
     */
    @PostMapping("/status/{status}")
    @Operation(summary = "启用或禁用员工账号", description = "启用或禁用员工账号")
    public Result startOrStop(@PathVariable Integer status, Long id) {
        log.info("启用或禁用员工账号，状态：{}，id：{}", status, id);
        employeeService.startOrStop(status, id);
        return Result.success();
    }

    /**
     * 根据id查询员工信息
     * @param id
     * @return
     */
    @GetMapping("/{id}")
    @Operation(summary = "根据id查询员工信息", description = "根据员工id查询员工信息")
    public Result<Employee> getById(@PathVariable Long id) {
        log.debug("根据id查询员工信息，id：{}", id);
        Employee employee = employeeService.getById(id);
        return Result.success(employee);
    }

    /**
     * 删除员工
     * @param id
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "删除员工", description = "仅本店管理员可以永久删除普通员工",
            security = @SecurityRequirement(name = OpenApiConfiguration.ADMIN_TOKEN_SCHEME))
    @ApiResponse(responseCode = "401", description = "管理端令牌无效或账号未启用", content = @Content)
    @ApiResponse(responseCode = "403", description = "只有内置管理员可以删除员工")
    public Result<Void> deleteById(@PathVariable Long id) {
        employeeService.deleteById(id);
        log.info("已删除员工，id：{}", id);
        return Result.success();
    }

    /**
     * 修改员工信息
     * @param employeeDTO
     * @return
     */
    @PutMapping
    @Operation(summary = "修改员工信息", description = "修改员工信息")
    public Result update(@RequestBody EmployeeDTO employeeDTO) {
        // 仅记录员工 ID，避免手机号和身份证号进入日志。
        log.info("修改员工信息，员工ID：{}", employeeDTO.getId());
        employeeService.update(employeeDTO);
        return Result.success();
    }
}
