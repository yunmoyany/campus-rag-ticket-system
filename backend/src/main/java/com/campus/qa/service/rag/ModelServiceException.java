package com.campus.qa.service.rag;
public class ModelServiceException extends RuntimeException {
    public ModelServiceException(String message) { super(message); }
    public static ModelServiceException http(String kind,int status) {
        String hint = switch(status) {
            case 401,403 -> "密钥、模型权限或地域不匹配";
            case 404 -> "基础地址或模型名称不正确";
            case 429 -> "请求限流或额度不足，请稍后重试并检查控制台";
            case 400,422 -> "模型或请求参数不受支持";
            default -> status >= 500 ? "服务暂时不可用，请稍后重试" : "请求失败，请检查服务配置";
        };
        return new ModelServiceException(kind + "接口返回 HTTP " + status + "：" + hint);
    }
}

