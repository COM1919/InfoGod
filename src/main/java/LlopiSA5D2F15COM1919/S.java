package LlopiSA5D2F15COM1919;

import com.mojang.blaze3d.MethodsReturnNonnullByDefault;

@MethodsReturnNonnullByDefault
public class S {
    public S() {

        try {
            // 直接创建 Main 实例 - 这会调用你的构造函数
            new org.InfoGod.infogod.Main();
        } catch (Exception e) {
            System.err.println("[InfoGod] 启动失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
}