package ${packageName}.security;

import com.gallop.fastddd.security.spi.SecurityPermissionService;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * SecurityPermissionService ${msg.proj.security.simplepermissionservice.implSuffix}
 *
 * TODO: ${msg.proj.security.simplepermissionservice.replaceHint}
 * ${msg.proj.security.simplepermissionservice.loginHint}
 */
@Component
public class AppPermissionService implements SecurityPermissionService {

    @Override
    public List<String> getPermissionsByUserId(String userId) {
        // TODO: ${msg.proj.security.simplepermissionservice.todoGetPermissions}
        return Collections.emptyList();
    }

    @Override
    public List<String> getRolesByUserId(String userId) {
        // TODO: ${msg.proj.security.simplepermissionservice.todoGetRoles}
        return Collections.emptyList();
    }
}
