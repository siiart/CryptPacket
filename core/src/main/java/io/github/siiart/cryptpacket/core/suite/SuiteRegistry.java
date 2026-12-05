package io.github.siiart.cryptpacket.core.suite;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Immutable lookup of suites by wire id. */
public final class SuiteRegistry {

    private final Map<String, HandshakeSuite> suites = new LinkedHashMap<>();

    private SuiteRegistry(HandshakeSuite... suites) {
        for (HandshakeSuite suite : suites) {
            if (this.suites.putIfAbsent(SuiteIds.require(suite.id()), suite) != null) {
                throw new IllegalArgumentException("duplicate suite id: " + suite.id());
            }
        }
    }

    public static SuiteRegistry of(HandshakeSuite... suites) {
        return new SuiteRegistry(suites);
    }

    public static SuiteRegistry defaults() {
        return of(NoiseNxSuite.hybrid(), NoiseNxSuite.hybridAesGcm(), new NoiseNxSuite(), NoiseNxSuite.aesGcm(),
                NoiseNxSuite.hybrid1024(), NoiseNxSuite.hybrid1024AesGcm());
    }

    public Optional<HandshakeSuite> find(String id) {
        return Optional.ofNullable(suites.get(id));
    }
}
