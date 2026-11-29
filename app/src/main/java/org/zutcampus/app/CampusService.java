package org.zutcampus.app;

enum CampusService {
    WATER("饮水", "社慧通 · 支付宝小程序", "社慧通", "¥", "com.eg.android.AlipayGphone",
            "", "在支付宝搜索「社慧通小助手」，或用支付宝扫描饮水机二维码。"),
    SHOWER("洗澡", "趣智校园", "趣智校园", "¥", "com.klcxkj.zqxy",
            "", "在趣智校园中查看洗澡余额和消费记录。"),
    POWER("宿舍电费", "易校园", "易校园", "¥", "cn.com.yunma.school.app",
            "https://www.yixiaoyuan.com/school.html", "在易校园里选择校区和宿舍，查询电费余额或剩余电量。");

    final String title;
    final String subtitle;
    final String vendor;
    final String defaultUnit;
    final String packageName;
    final String infoUrl;
    final String instructions;

    CampusService(String title, String subtitle, String vendor, String defaultUnit,
            String packageName, String infoUrl, String instructions) {
        this.title = title;
        this.subtitle = subtitle;
        this.vendor = vendor;
        this.defaultUnit = defaultUnit;
        this.packageName = packageName;
        this.infoUrl = infoUrl;
        this.instructions = instructions;
    }
}
