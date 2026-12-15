// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.vtj.mutpa

import evaka.core.FullApplicationTest
import evaka.core.MutpaEnv
import evaka.core.VtjXroadEnv
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import org.junit.jupiter.api.BeforeEach
import org.mockito.kotlin.mock
import org.springframework.beans.factory.annotation.Autowired

class MutpaModificationsServiceIntegrationTestBase(resetDbBeforeEach: Boolean) :
    FullApplicationTest(resetDbBeforeEach = resetDbBeforeEach) {

    @Autowired protected lateinit var asyncJobRunner: AsyncJobRunner<AsyncJob>

    protected lateinit var mutpaClient: MutpaClient
    protected lateinit var mutpaModificationsService: MutpaModificationsService
    protected lateinit var requestCustomizerMock: MutpaRequestCustomizer

    @BeforeEach
    fun initMutpaModificationService() {
        assert(httpPort > 0)
        val mockMutpaBaseUrl = "http://localhost:$httpPort/mock-integration/mutpa/api/v1"
        requestCustomizerMock = mock()
        mutpaClient =
            MutpaClient(
                jsonMapper,
                listOf(requestCustomizerMock),
                VtjXroadEnv.fromEnvironment(env).copy(keyStore = null, trustStore = null),
                MutpaEnv.fromEnvironment(env).copy(url = mockMutpaBaseUrl),
            )
        mutpaModificationsService = MutpaModificationsService(mutpaClient, asyncJobRunner, evakaEnv)
    }
}
