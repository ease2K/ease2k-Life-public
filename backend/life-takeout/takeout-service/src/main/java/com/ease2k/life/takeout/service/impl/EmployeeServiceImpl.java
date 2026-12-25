package com.ease2k.life.takeout.service.impl;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.EmployeePasswords;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.constant.StatusConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.EmployeeDTO;
import com.ease2k.life.takeout.dto.EmployeeLoginDTO;
import com.ease2k.life.takeout.dto.EmployeePageQueryDTO;
import com.ease2k.life.takeout.dto.PasswordEditDTO;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.exception.AccountLockedException;
import com.ease2k.life.takeout.exception.AccountNotFoundException;
import com.ease2k.life.takeout.exception.BaseException;
import com.ease2k.life.takeout.exception.EmployeeDeletionForbiddenException;
import com.ease2k.life.takeout.exception.PasswordEditFailedException;
import com.ease2k.life.takeout.exception.PasswordErrorException;
import com.ease2k.life.takeout.mapper.EmployeeMapper;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.service.EmployeeService;
import org.springframework.beans.BeanUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class EmployeeServiceImpl implements EmployeeService {

    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;
    private static final Pattern BCRYPT_PREFIX = Pattern.compile("^\\$2[aby]\\$");
    // 必需依赖由构造器统一注入。
    private final EmployeeMapper employeeMapper;

    /**
     * 员工登录
     *
     * @param employeeLoginDTO
     * @return
     */
    @Override
    public Employee login(EmployeeLoginDTO employeeLoginDTO) {
        String username = employeeLoginDTO.getUsername();
        String password = employeeLoginDTO.getPassword();

        //1、根据用户名查询数据库中的数据
        Employee employee = employeeMapper.getByUsername(username);

        //2、处理各种异常情况（用户名不存在、密码不对、账号被锁定）
        if (employee == null) {
            //账号不存在
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }

        String storedPassword = employee.getPassword();
        if (!matchesPassword(password, storedPassword)) {
            throw new PasswordErrorException(MessageConstant.PASSWORD_ERROR);
        }

        if (!StatusConstant.ENABLE.equals(employee.getStatus())) {
            //账号被锁定
            throw new AccountLockedException(MessageConstant.ACCOUNT_LOCKED);
        }

        //旧密码校验成功后，用随机盐生成 BCrypt 哈希并更新数据库
        if (!isBcryptPassword(storedPassword)) {
            String passwordHash = EmployeePasswords.hashPassword(password.getBytes(StandardCharsets.UTF_8));
            if (employeeMapper.updatePasswordIfUnchanged(employee.getId(), storedPassword, passwordHash,
                    StatusConstant.ENABLE) == 0) {
                throw new PasswordErrorException(MessageConstant.PASSWORD_ERROR);
            }
            employee.setPassword(passwordHash);
        }

        //3、返回实体对象
        return employee;
    }

    /**
     * 修改密码
     *
     * @param request
     */
    @Override
    public void editPassword(PasswordEditDTO request) {
        Long employeeId = BaseContext.getCurrentId();
        // 修改密码时以当前登录员工身份为准。
        if (employeeId == null || !employeeId.equals(request.getEmpId())) {
            throw new PasswordEditFailedException(MessageConstant.EMPLOYEE_PASSWORD_SELF_ONLY);
        }

        String newPassword = request.getNewPassword();
        if (!StringUtils.hasText(newPassword)
                || newPassword.codePointCount(0, newPassword.length()) < MIN_PASSWORD_LENGTH) {
            throw new PasswordEditFailedException(String.format(
                    Locale.ROOT, MessageConstant.EMPLOYEE_PASSWORD_TOO_SHORT, MIN_PASSWORD_LENGTH));
        }
        byte[] newPasswordBytes = newPassword.getBytes(StandardCharsets.UTF_8);
        if (newPasswordBytes.length > BCRYPT_MAX_PASSWORD_BYTES) {
            throw new PasswordEditFailedException(String.format(
                    Locale.ROOT, MessageConstant.EMPLOYEE_PASSWORD_TOO_LONG, BCRYPT_MAX_PASSWORD_BYTES));
        }
        if (!EmployeePasswords.hasRequiredPasswordCharacters(newPassword)) {
            throw new PasswordEditFailedException(MessageConstant.EMPLOYEE_PASSWORD_COMPLEXITY_INVALID);
        }

        Employee employee = getRequiredEmployee(employeeId);
        if (!StatusConstant.ENABLE.equals(employee.getStatus())) {
            throw new AccountLockedException(MessageConstant.ACCOUNT_LOCKED);
        }
        String storedPassword = employee.getPassword();
        if (!matchesPassword(request.getOldPassword(), storedPassword)) {
            throw new PasswordEditFailedException(MessageConstant.EMPLOYEE_CURRENT_PASSWORD_ERROR);
        }

        String passwordHash = EmployeePasswords.hashPassword(newPasswordBytes);
        if (employeeMapper.updatePasswordIfUnchanged(employeeId, storedPassword, passwordHash,
                StatusConstant.ENABLE) == 0) {
            throw new PasswordEditFailedException(MessageConstant.EMPLOYEE_PASSWORD_STATE_CHANGED);
        }
    }

    /**
     * 查询仍启用的员工授权信息，禁用账号不再持有接口或通知权限。
     */
    @Override
    public Employee getEnabledAccess(Long id) {
        Employee employee = employeeMapper.getAccessById(id);
        return employee != null && StatusConstant.ENABLE.equals(employee.getStatus()) ? employee : null;
    }

    /**
     * 查询员工的业务权限，保留角色由服务端单独判断。
     */
    @Override
    public List<String> getPermissions(Long id) {
        Employee employee = employeeMapper.getAccessById(id);
        if (employee == null || AdminPermission.platform(employee)) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
        return AdminPermission.businessPermissionsOf(employee);
    }

    /**
     * 更新普通员工权限，并由持久化层记录修改人和时间。
     */
    @Override
    public void updatePermissions(Long id, List<String> permissions) {
        requireEditableEmployee(id);
        Employee employee = Employee.builder()
                .id(id)
                .permissionMask(AdminPermission.maskOf(permissions))
                .build();
        if (employeeMapper.updatePermissionMask(employee) == 0) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
    }

    /**
     * 新增员工
     * @param employeeDTO
     */
    @Override
    public String save(EmployeeDTO employeeDTO) {
        requireUnreservedUsername(employeeDTO.getUsername());
        Employee employee = new Employee();
        BeanUtils.copyProperties(employeeDTO, employee);
        employee.setStatus(StatusConstant.ENABLE);

        String initialPassword = EmployeePasswords.generateInitialPassword();
        employee.setPassword(EmployeePasswords.hashPassword(initialPassword.getBytes(StandardCharsets.UTF_8)));
        employeeMapper.insert(employee);
        return initialPassword;
    }

    /**
     * 查询员工目录和实时权限。
     * @param employeePageQueryDTO 分页及姓名、账号筛选条件
     * @return 本店员工分页结果
     */
    @Override
    public PageResult pageQuery(EmployeePageQueryDTO employeePageQueryDTO) {
        PageQuerySupport.validate(employeePageQueryDTO.getPage(), employeePageQueryDTO.getPageSize());
        // Mapper 抛异常时也要清除当前线程的分页上下文。
        try (var scope = PageHelper.startPage(employeePageQueryDTO.getPage(), employeePageQueryDTO.getPageSize());
             Page<Employee> page = employeeMapper.pageQuery(employeePageQueryDTO)) {
            // 列表和登录使用同一角色判断，拥有全部业务权限的员工仍不能管理员工。
            page.forEach(employee -> {
                employee.setRole(AdminPermission.owner(employee) ? "OWNER" : "STAFF");
                employee.setPermissions(AdminPermission.businessPermissionsOf(employee));
            });
            return new PageResult(page.getTotal(), page.getResult());
        }
    }

    /**
     * 启用或禁用员工账号
     * @param status
     * @param id
     */
    @Override
    public void startOrStop(Integer status, Long id) {
        if (!StatusConstant.ENABLE.equals(status) && !StatusConstant.DISABLE.equals(status)) {
            throw new BaseException(MessageConstant.EMPLOYEE_STATUS_INVALID);
        }
        requireEditableEmployee(id);

        Employee employee = Employee.builder()
                .id(id)
                .status(status)
                .build();
        if (employeeMapper.update(employee) == 0) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
    }

    /**
     * 查询本店员工，平台身份不进入员工目录。
     * @param id 员工编号
     * @return 屏蔽密码的员工信息
     */
    @Override
    public Employee getById(Long id) {
        Employee employee = getRequiredEmployee(id);
        if (AdminPermission.platform(employee)) throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        employee.setPassword("****");
        return employee;
    }

    /**
     * 删除本店普通员工，保留平台及店长账号。
     * @param id 员工编号
     */
    @Override
    public void deleteById(Long id) {
        // 使用已验证的登录账号判断权限，删除请求只接收目标员工 ID。
        Long currentId = BaseContext.getCurrentId();
        Employee operator = currentId == null ? null : employeeMapper.getById(currentId);
        if (operator == null || !StatusConstant.ENABLE.equals(operator.getStatus())
                || !AdminPermission.owner(operator)) {
            throw new EmployeeDeletionForbiddenException(MessageConstant.EMPLOYEE_DELETE_ADMIN_ONLY);
        }

        Employee employee = getRequiredEmployee(id);
        if (AdminPermission.owner(employee) || AdminPermission.platform(employee)) {
            throw new BaseException(MessageConstant.BUILT_IN_ADMIN_DELETE_FORBIDDEN);
        }
        if (employeeMapper.deleteById(id) == 0) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
    }

    /**
     * 修改员工信息
     * @param employeeDTO
     */
    @Override
    public void update(EmployeeDTO employeeDTO) {
        requireEditableEmployee(employeeDTO.getId());
        requireUnreservedUsername(employeeDTO.getUsername());

        Employee employee = new Employee();
        BeanUtils.copyProperties(employeeDTO, employee);
        //employee.setUpdateTime(LocalDateTime.now());
        //employee.setUpdateUser(BaseContext.getCurrentId());

        if (employeeMapper.update(employee) == 0) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
    }

    /**
     * 密码是否匹配
     * @param password
     * @param storedPassword
     * @return
     */
    private boolean matchesPassword(String password, String storedPassword) {
        if (password == null) {
            return false;
        }
        byte[] passwordBytes = password.getBytes(StandardCharsets.UTF_8);
        if (passwordBytes.length > BCRYPT_MAX_PASSWORD_BYTES) {
            return false;
        }

        // 兼容旧账号首次登录或修改密码。
        if (isBcryptPassword(storedPassword)) {
            return BCrypt.verifyer().verify(passwordBytes, storedPassword.getBytes(StandardCharsets.US_ASCII)).verified;
        }
        return password.equals(storedPassword);
    }

    private boolean isBcryptPassword(String storedPassword) {
        return storedPassword != null && BCRYPT_PREFIX.matcher(storedPassword).find();
    }

    /**
     * 门店不能变更平台身份或店长身份。
     * @param id 目标账号
     * @throws BaseException 保留账号禁止编辑
     */
    private void requireEditableEmployee(Long id) {
        Employee employee = getRequiredEmployee(id);
        if (AdminPermission.owner(employee) || AdminPermission.platform(employee)) {
            throw new BaseException(MessageConstant.BUILT_IN_ADMIN_UPDATE_FORBIDDEN);
        }
    }

    private void requireUnreservedUsername(String username) {
        if (username != null && AdminPermission.isAdministrator(username.strip())) {
            throw new BaseException(MessageConstant.BUILT_IN_ADMIN_USERNAME_RESERVED);
        }
    }

    private Employee getRequiredEmployee(Long id) {
        Employee employee = id == null ? null : employeeMapper.getById(id);
        if (employee == null) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
        return employee;
    }
}
