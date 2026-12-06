package com.fincore.config;
import com.fincore.user.*;import org.springframework.boot.ApplicationRunner;import org.springframework.context.annotation.Bean;import org.springframework.context.annotation.Configuration;import org.springframework.core.env.Environment;import org.springframework.security.crypto.password.PasswordEncoder;
@Configuration
public class DevelopmentUserSeeder{
 @Bean ApplicationRunner seedPrivilegedUsers(UserRepository users,PasswordEncoder encoder,Environment env){return args->{seed(users,encoder,env,"FINCORE_ADMIN_EMAIL","FINCORE_ADMIN_PASSWORD","ADMIN");seed(users,encoder,env,"FINCORE_OPERATIONS_EMAIL","FINCORE_OPERATIONS_PASSWORD","OPERATIONS");};}
 private void seed(UserRepository users,PasswordEncoder encoder,Environment env,String emailKey,String passwordKey,String role){String email=env.getProperty(emailKey),password=env.getProperty(passwordKey);if(email==null&&password==null)return;if(email==null||password==null||password.length()<12)throw new IllegalStateException(emailKey+" and a 12+ character "+passwordKey+" are both required");if(users.findByEmailIgnoreCase(email).isEmpty())users.save(new User(email.toLowerCase(),encoder.encode(password),role+" User",role));}
}
