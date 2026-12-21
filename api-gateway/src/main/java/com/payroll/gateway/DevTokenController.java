package com.payroll.gateway;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("dev")
@RequestMapping("/dev")
public class DevTokenController {

    public record DemoUser(String username, String name, List<String> roles, String employeeCode) {}

    public record TokenRequest(String username) {}

    static final List<DemoUser> USERS = List.of(
            new DemoUser("admin", "Asha Admin", List.of("PAYROLL_ADMIN", "HR_ADMIN"), null),
            new DemoUser("payroll", "Pranav Payroll", List.of("PAYROLL_ADMIN"), null),
            new DemoUser("hr", "Hema HR", List.of("HR_ADMIN"), null),
            new DemoUser("employee1", "Employee E1001", List.of("EMPLOYEE"), "E1001"),
            new DemoUser("employee2", "Employee E1002", List.of("EMPLOYEE"), "E1002"));

    private final NimbusJwtEncoder encoder;

    public DevTokenController(@Value("${dev.jwt-secret}") String secret) {
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @GetMapping("/users")
    public List<DemoUser> users() {
        return USERS;
    }

    @PostMapping("/token")
    public Map<String, Object> token(@RequestBody TokenRequest request) {
        DemoUser u = USERS.stream().filter(x -> x.username().equals(request.username())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown demo user"));
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .subject(u.username())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(8 * 3600))
                .claim("preferred_username", u.username())
                .claim("name", u.name())
                .claim("roles", u.roles());
        if (u.employeeCode() != null) {
            claims.claim("employee_code", u.employeeCode());
        }
        String jwt = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
        return Map.of("access_token", jwt, "token_type", "Bearer", "expires_in", 8 * 3600, "user", u);
    }
}
