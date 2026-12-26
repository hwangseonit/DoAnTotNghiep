package com.dcm.demo.local;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

/**
 * Client R2/S3 thay thế cho profile local: JDK dynamic proxy của interface, không dùng AWS SDK để
 * tạo client thật, không mở kết nối mạng.
 *
 * <ul>
 *   <li>Method quản lý: {@code close()} → no-op; {@code serviceName()} → "s3";
 *       {@code equals/hashCode/toString} → giá trị cục bộ.</li>
 *   <li>Mọi method dữ liệu (putObject, getObject, presign..., v.v.) → fail-closed bằng IllegalStateException
 *       tại thời điểm gọi, không phải lúc tạo bean.</li>
 * </ul>
 * Không có @Component: chỉ được đăng ký bởi LocalIsolationRegistryPostProcessor.
 */
public final class LocalR2Clients {

    private LocalR2Clients() {
    }

    public static S3Client s3Client() {
        return disabledProxy(S3Client.class);
    }

    public static S3Presigner presigner() {
        return disabledProxy(S3Presigner.class);
    }

    static <T> T disabledProxy(Class<T> type) {
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            if (method.getDeclaringClass() == Object.class) {
                return switch (name) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "pk-local-disabled-" + type.getSimpleName();
                    default -> throw new IllegalStateException("[pk-local] method không hỗ trợ: " + name);
                };
            }
            if (method.getParameterCount() == 0 && "close".equals(name)) {
                return null;
            }
            if (method.getParameterCount() == 0 && "serviceName".equals(name)) {
                return "s3";
            }
            throw new IllegalStateException("[pk-local] R2/S3 bị vô hiệu hóa ở profile local: "
                    + type.getSimpleName() + "." + name);
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}