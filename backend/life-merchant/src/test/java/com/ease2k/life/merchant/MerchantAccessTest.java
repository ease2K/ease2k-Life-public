package com.ease2k.life.merchant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证平台、门店和强制改密会话的附加访问限制。
 */
class MerchantAccessTest {
    /**
     * 平台不能进入门店业务，门店不能管理平台，两者都保留本人操作。
     */
    @Test
    void separateRoles() {
        assertTrue(MerchantAccess.PLATFORM.allows(true, false));
        assertFalse(MerchantAccess.PLATFORM.allows(false, false));
        assertTrue(MerchantAccess.STORE.allows(false, false));
        assertFalse(MerchantAccess.STORE.allows(true, false));
        for (boolean platform : new boolean[]{true, false}) {
            assertTrue(MerchantAccess.SELF.allows(platform, false));
            assertTrue(MerchantAccess.SHARED.allows(platform, false));
        }
    }

    /**
     * 即使持有平台权限，首次改密前也只能操作本人账号。
     */
    @Test
    void restrictedSession() {
        for (var target : MerchantAccess.values()) {
            assertEquals(target == MerchantAccess.SELF, target.allows(true, true));
            assertEquals(target == MerchantAccess.SELF, target.allows(false, true));
        }
    }
}
