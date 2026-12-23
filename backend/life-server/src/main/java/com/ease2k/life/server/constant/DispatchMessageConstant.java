package com.ease2k.life.server.constant;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 派单与骑手工作台共用的业务提示。
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DispatchMessageConstant {
    public static final String PROFILE = "请选择本店在职员工，填写六位区县编码或留空，容量为 1 至 10 单";
    public static final String BUSY = "请先完成或转派在途任务，再下线或调整配置";
    public static final String UNAVAILABLE = "骑手不在线、已满载、区域不符或已在处理本单";
    public static final String STALE = "任务已变化或无权处理，请刷新后重试";
}
