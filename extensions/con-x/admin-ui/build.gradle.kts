/*
 *  Copyright (c) 2026 Fraunhofer-Gesellschaft zur Foerderung der angewandten Forschung e.V. (represented by Fraunhofer ISST)
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 *
 *  Contributors:
 *       Fraunhofer ISST - initial API and implementation
 *
 */

plugins {
    id("java")
}

repositories { mavenCentral() }

val edcVersion = project.property("con-x-edcVersion") as String

dependencies {
    // EDC SPIs: compiled against the published artifacts in the version the launchers run (con-x-edcVersion),
    // not against the fork's source modules.
    implementation("org.eclipse.edc:core-spi:${edcVersion}")
    implementation("org.eclipse.edc:web-spi:${edcVersion}")
    implementation("org.eclipse.edc:transaction-spi:${edcVersion}")
    implementation("org.eclipse.edc:identity-hub-spi:${edcVersion}")
    implementation("org.eclipse.edc:participant-context-spi:${edcVersion}")
    implementation("org.eclipse.edc:did-spi:${edcVersion}")
    implementation("org.eclipse.edc:keypair-spi:${edcVersion}")
    implementation("org.eclipse.edc:verifiable-credential-spi:${edcVersion}")
    implementation("org.eclipse.edc:holder-credential-request-spi:${edcVersion}")
    implementation("org.eclipse.edc:issuerservice-holder-spi:${edcVersion}")
    implementation("org.eclipse.edc:issuerservice-credential-spi:${edcVersion}")
    implementation("org.eclipse.edc:issuerservice-issuance-spi:${edcVersion}")
    // Revocation list services, instantiated without cache for the on-demand revocation check.
    implementation("org.eclipse.edc:verifiable-credentials-lib:${edcVersion}")
    implementation("org.eclipse.edc:http-spi:${edcVersion}")
    implementation("org.eclipse.edc:token-spi:${edcVersion}")

    implementation("org.thymeleaf:thymeleaf:3.1.7.RELEASE")

    testImplementation("org.eclipse.edc:junit:${edcVersion}") {
        exclude(group = "org.junit.jupiter")
        exclude(group = "org.junit.platform")
        exclude(group = "org.junit")
    }
    testImplementation(platform("org.junit:junit-bom:${property("junitVersion")}"))
    testImplementation("org.junit.jupiter:junit-jupiter-api:${property("junitVersion")}")
    testImplementation("org.mockito:mockito-core:${property("mockitoVersion")}")
    testImplementation("org.assertj:assertj-core:${property("assertjVersion")}")
    testRuntimeOnly("org.glassfish.jersey.core:jersey-common:4.0.2") // JAX-RS RuntimeDelegate for Response/Cookie in tests
}
