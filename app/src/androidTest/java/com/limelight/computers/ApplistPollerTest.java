package com.limelight.computers;

import android.content.Intent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ServiceTestRule;

import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.StringReader;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ApplistPollerTest {
    private static final String APP_LIST = "<root status_code=\"200\"><App>" +
            "<AppTitle>Desktop</AppTitle><ID>1</ID><IsHdrSupported>0</IsHdrSupported>" +
            "</App></root>";

    @Rule
    public final ServiceTestRule serviceRule = new ServiceTestRule();

    private MockWebServer sunshine;
    private MockWebServer cloudgame;
    private ComputerManagerService.ComputerManagerBinder binder;
    private ComputerManagerService.ApplistPoller poller;
    private ComputerDetails computer;

    @Before
    public void setUp() throws Exception {
        HeldCertificate certificate = new HeldCertificate.Builder()
                .commonName("Sunshine regression test").rsa2048().build();
        HandshakeCertificates tls = new HandshakeCertificates.Builder()
                .heldCertificate(certificate).build();
        sunshine = new MockWebServer();
        sunshine.useHttps(tls.sslSocketFactory(), false);
        sunshine.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/applist?")) {
                    return new MockResponse().setBody(APP_LIST);
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        sunshine.start();

        computer = new ComputerDetails();
        computer.uuid = UUID.randomUUID().toString();
        computer.name = "Sunshine regression test";
        computer.state = ComputerDetails.State.ONLINE;
        computer.pairState = PairingManager.PairState.PAIRED;
        computer.activeAddress = new ComputerDetails.AddressTuple("127.0.0.1", sunshine.getPort());
        computer.httpsPort = sunshine.getPort();
        computer.serverCert = certificate.certificate();

        Intent intent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                ComputerManagerService.class);
        binder = (ComputerManagerService.ComputerManagerBinder) serviceRule.bindService(intent);
        binder.waitForReady();
    }

    @After
    public void tearDown() throws Exception {
        if (poller != null) {
            poller.stop();
        }
        if (binder != null) {
            binder.stopPolling();
        }
        if (sunshine != null) {
            sunshine.shutdown();
        }
        if (cloudgame != null) {
            cloudgame.shutdown();
        }
    }

    private void assertAppListLoaded() throws Exception {
        CountDownLatch loaded = new CountDownLatch(1);
        binder.startPolling(details -> {
            if (computer.uuid.equals(details.uuid) && APP_LIST.equals(details.rawAppList)) {
                loaded.countDown();
            }
        });
        poller = binder.createAppListPoller(computer);
        poller.start();
        assertTrue("The paired PC's app list must load without crashing",
                loaded.await(15, TimeUnit.SECONDS));
        List<NvApp> apps = NvHTTP.getAppListByReader(new StringReader(computer.rawAppList));
        assertEquals(1, apps.size());
        assertEquals("Desktop", apps.get(0).getAppName());
        assertEquals(1, apps.get(0).getAppId());
    }

    @Test
    public void pairedSunshineWithoutCloudgameLoadsAppsOverPinnedHttps() throws Exception {
        // This is an ordinary PIN-paired Sunshine host. Before the fix the poller
        // constructs CloudgameService(null, "") and kills the Android process.
        assertFalse(computer.HasCloudgameService());
        assertNull(computer.cloudgameAddress);
        assertAppListLoaded();
        RecordedRequest request = sunshine.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertTrue(request.getPath().startsWith("/applist?"));
        assertNotNull(request.getHandshake());
    }

    @Test
    public void incompleteCloudgameEndpointFallsBackToSunshine() throws Exception {
        computer.cloudgamePort = 47986;
        assertNull(computer.cloudgameAddress);
        assertAppListLoaded();
        assertEquals(1, sunshine.getRequestCount());
    }

    @Test
    public void advertisedCloudgameStillUsesItsServiceAndToken() throws Exception {
        cloudgame = new MockWebServer();
        cloudgame.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (!"Bearer regression-test-token".equals(request.getHeader("Authorization"))) {
                    return new MockResponse().setResponseCode(401);
                }
                if (request.getPath().startsWith("/serverinfo?")) {
                    return new MockResponse().setBody("<root status_code=\"200\"/>");
                }
                if (request.getPath().startsWith("/applist?")) {
                    return new MockResponse().setBody(APP_LIST);
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        cloudgame.start();
        computer.cloudgamePort = cloudgame.getPort();
        computer.cloudgameAddress = new ComputerDetails.AddressTuple("127.0.0.1", cloudgame.getPort());
        computer.cloudgameJWTToken = "regression-test-token";
        assertAppListLoaded();
        assertEquals(0, sunshine.getRequestCount());
        assertEquals(2, cloudgame.getRequestCount());
    }
}
