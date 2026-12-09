package com.veriledger.redis;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;
    private String trustedProxies = "127.0.0.1,::1,0:0:0:0:0:0:0:1";
    private int loginMaxRequests = 5;
    private long loginWindowSeconds = 60;
    private int registerMaxRequests = 5;
    private long registerWindowSeconds = 3600;
    private int proofGenerationMaxRequests = 3;
    private long proofGenerationWindowSeconds = 600;
    private int proofVerificationMaxRequests = 30;
    private long proofVerificationWindowSeconds = 60;
    private int activateMaxRequests = 10;
    private long activateWindowSeconds = 3600;
    private int changePasswordMaxRequests = 10;
    private long changePasswordWindowSeconds = 3600;
    private int transactionsMaxRequests = 120;
    private long transactionsWindowSeconds = 60;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTrustedProxies() {
        return trustedProxies;
    }

    public void setTrustedProxies(String trustedProxies) {
        this.trustedProxies = trustedProxies;
    }

    public Set<String> getTrustedProxySet() {
        if (trustedProxies == null || trustedProxies.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(trustedProxies.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public int getLoginMaxRequests() {
        return loginMaxRequests;
    }

    public void setLoginMaxRequests(int loginMaxRequests) {
        this.loginMaxRequests = loginMaxRequests;
    }

    public long getLoginWindowSeconds() {
        return loginWindowSeconds;
    }

    public void setLoginWindowSeconds(long loginWindowSeconds) {
        this.loginWindowSeconds = loginWindowSeconds;
    }

    public int getRegisterMaxRequests() {
        return registerMaxRequests;
    }

    public void setRegisterMaxRequests(int registerMaxRequests) {
        this.registerMaxRequests = registerMaxRequests;
    }

    public long getRegisterWindowSeconds() {
        return registerWindowSeconds;
    }

    public void setRegisterWindowSeconds(long registerWindowSeconds) {
        this.registerWindowSeconds = registerWindowSeconds;
    }

    public int getProofGenerationMaxRequests() {
        return proofGenerationMaxRequests;
    }

    public void setProofGenerationMaxRequests(int proofGenerationMaxRequests) {
        this.proofGenerationMaxRequests = proofGenerationMaxRequests;
    }

    public long getProofGenerationWindowSeconds() {
        return proofGenerationWindowSeconds;
    }

    public void setProofGenerationWindowSeconds(long proofGenerationWindowSeconds) {
        this.proofGenerationWindowSeconds = proofGenerationWindowSeconds;
    }

    public int getProofVerificationMaxRequests() {
        return proofVerificationMaxRequests;
    }

    public void setProofVerificationMaxRequests(int proofVerificationMaxRequests) {
        this.proofVerificationMaxRequests = proofVerificationMaxRequests;
    }

    public long getProofVerificationWindowSeconds() {
        return proofVerificationWindowSeconds;
    }

    public void setProofVerificationWindowSeconds(long proofVerificationWindowSeconds) {
        this.proofVerificationWindowSeconds = proofVerificationWindowSeconds;
    }

    public int getActivateMaxRequests() {
        return activateMaxRequests;
    }

    public void setActivateMaxRequests(int activateMaxRequests) {
        this.activateMaxRequests = activateMaxRequests;
    }

    public long getActivateWindowSeconds() {
        return activateWindowSeconds;
    }

    public void setActivateWindowSeconds(long activateWindowSeconds) {
        this.activateWindowSeconds = activateWindowSeconds;
    }

    public int getChangePasswordMaxRequests() {
        return changePasswordMaxRequests;
    }

    public void setChangePasswordMaxRequests(int changePasswordMaxRequests) {
        this.changePasswordMaxRequests = changePasswordMaxRequests;
    }

    public long getChangePasswordWindowSeconds() {
        return changePasswordWindowSeconds;
    }

    public void setChangePasswordWindowSeconds(long changePasswordWindowSeconds) {
        this.changePasswordWindowSeconds = changePasswordWindowSeconds;
    }

    public int getTransactionsMaxRequests() {
        return transactionsMaxRequests;
    }

    public void setTransactionsMaxRequests(int transactionsMaxRequests) {
        this.transactionsMaxRequests = transactionsMaxRequests;
    }

    public long getTransactionsWindowSeconds() {
        return transactionsWindowSeconds;
    }

    public void setTransactionsWindowSeconds(long transactionsWindowSeconds) {
        this.transactionsWindowSeconds = transactionsWindowSeconds;
    }
}
