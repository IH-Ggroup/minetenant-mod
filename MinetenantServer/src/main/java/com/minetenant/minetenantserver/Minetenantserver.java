package com.minetenant.minetenantserver;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minetenant.minetenantserver.buildjob.BuildJobPoller;
import com.minetenant.minetenantserver.buildjob.InMemoryBuildJobRecords;
import com.minetenant.minetenantserver.buildjob.PendingBuildQueue;
import com.minetenant.minetenantserver.catalog.FixtureCatalogService;
import com.minetenant.minetenantserver.catalog.HonoProductDetailService;
import com.minetenant.minetenantserver.catalog.ExecutorPollScheduler;
import com.minetenant.minetenantserver.catalog.HonoCatalogService;
import com.minetenant.minetenantserver.catalog.PollScheduler;
import com.minetenant.minetenantserver.catalog.PollingLifecycle;
import com.minetenant.minetenantserver.catalog.ProductCache;
import com.minetenant.minetenantserver.catalog.ProductPoller;
import com.minetenant.minetenantserver.catalog.ProductStatus;
import com.minetenant.minetenantserver.catalog.ProductSummary;
import com.minetenant.minetenantserver.config.HonoConfig;
import com.minetenant.minetenantserver.config.HonoConfigLoader;
import com.minetenant.minetenantserver.growth.HonoStoreGrowthService;
import com.minetenant.minetenantserver.http.HonoApiClient;
import com.minetenant.minetenantserver.link.HonoLinkService;
import com.minetenant.minetenantserver.network.CatalogPacketHandler;
import com.minetenant.minetenantserver.network.CatalogRequest;
import com.minetenant.minetenantserver.network.CatalogResponse;
import com.minetenant.minetenantserver.network.LinkAccountRequest;
import com.minetenant.minetenantserver.network.LinkAccountResponse;
import com.minetenant.minetenantserver.network.LinkPacketHandler;
import com.minetenant.minetenantserver.network.PingPayload;
import com.minetenant.minetenantserver.network.PongPayload;
import com.minetenant.minetenantserver.network.ProductDetailPacketHandler;
import com.minetenant.minetenantserver.network.ProductDetailRequest;
import com.minetenant.minetenantserver.network.ProductDetailResponse;
import com.minetenant.minetenantserver.network.PurchaseAccepted;
import com.minetenant.minetenantserver.network.PurchasePacketHandler;
import com.minetenant.minetenantserver.network.PurchaseRequest;
import com.minetenant.minetenantserver.network.StoreGrowthPacketHandler;
import com.minetenant.minetenantserver.network.StoreGrowthRequest;
import com.minetenant.minetenantserver.network.StoreGrowthResponse;
import com.minetenant.minetenantserver.purchase.RetryingPurchase;
import com.minetenant.minetenantserver.store.MarkerPosition;
import com.minetenant.minetenantserver.store.StoreInteractionHandler;
import com.minetenant.minetenantserver.store.StoreInteractionListener;
import com.minetenant.minetenantserver.store.StoreMarker;
import com.minetenant.minetenantserver.store.StoreMarkerRegistry;
import com.minetenant.minetenantserver.store.StorePlot;

public class Minetenantserver implements ModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("minetenantserver");

    private static HonoConfig config;

    private static HonoApiClient apiClient;

    private static final ProductCache productCache = new ProductCache();

    /** 商品状態をpollで更新しているcache。配信への接続は別Issue。 */
    public static ProductCache getProductCache() {
        return productCache;
    }

    /** 検証前の建築job。失敗結果はログに出すだけ(ACKの保存と送信 #51 に差し替える)。 */
    private static final PendingBuildQueue buildQueue = new PendingBuildQueue(new InMemoryBuildJobRecords(),
            result -> LOGGER.info("Build result not sent yet: jobId={}, failureCode={}",
                    result.jobId(), result.failureCode()));

    /** 建築前の検証(#53)がjobを取り出す。 */
    public static PendingBuildQueue getBuildQueue() {
        return buildQueue;
    }

    public static HonoConfig getConfig() {
        return config;
    }

    public static HonoApiClient getApiClient() {
        return apiClient;
    }

    @Override
    public void onInitialize() {
        // 設定が不正なら例外でサーバー起動を止める
        config = HonoConfigLoader.load(
                FabricLoader.getInstance().getConfigDir().resolve(HonoConfigLoader.FILE_NAME));
        LOGGER.info("Loaded Hono config: {}", config);
        if (!config.hasToken()) {
            LOGGER.warn("{} is not set. Minecraft APIs cannot be called", HonoConfigLoader.ENV_TOKEN);
        }

        // Minecraft routeへのAuthorization(Bearer)はHonoApiClientがpathを見て付ける
        apiClient = new HonoApiClient(config, Map.of());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> apiClient.close());

        PayloadTypeRegistry.playC2S().register(PingPayload.ID, PingPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PongPayload.ID, PongPayload.CODEC);

        // 連携コードの受信と結果の返信
        PayloadTypeRegistry.playC2S().register(LinkAccountRequest.ID, LinkAccountRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(LinkAccountResponse.ID, LinkAccountResponse.CODEC);

        // 連携コード: Honoの連携APIで消費する。UUIDはServerが接続中playerから取る
        LinkPacketHandler.register(new HonoLinkService(apiClient));

        // 商品一覧の受信と結果の返信
        PayloadTypeRegistry.playC2S().register(CatalogRequest.ID, CatalogRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(CatalogResponse.ID, CatalogResponse.CODEC);

        // 商品一覧: 今はfixtureで返す(Hono接続は別Issue)。店舗登録(#39)ができるまではfixtureの店舗を登録済みとみなす
        Map<String, List<ProductSummary>> fixtureProducts = Map.of(
                "store-a", List.of(
                        new ProductSummary("product-a1", "store-a", "Sample shirt", 1000, ProductStatus.AVAILABLE),
                        new ProductSummary("product-a2", "store-a", "Sample hat", 500, ProductStatus.SOLD)),
                "store-empty", List.of());
        CatalogPacketHandler.register(new FixtureCatalogService(fixtureProducts), fixtureProducts::containsKey);

        // 商品状態をhono.poll-interval-secondsごとにpollしてcacheを更新する。店舗の供給元は今はfixture(#39で登録店舗に差し替える)
        PollScheduler pollScheduler = new ExecutorPollScheduler();
        ProductPoller productPoller = new ProductPoller(new HonoCatalogService(apiClient), productCache,
                fixtureProducts::keySet);
        PollingLifecycle pollingLifecycle = new PollingLifecycle(productPoller, pollScheduler,
                config.pollInterval());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (config.hasToken()) {
                pollingLifecycle.start();
            }
        });
        // Server停止時にpollを止める。scheduleのthreadもここで終了する(apiClientのcloseと順不同でも、残りの通信はREJECTEDになるだけ)
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> pollingLifecycle.stop());

        // 建築jobのclaim。処理側がないままclaimするとjobが失敗扱いになるため、設定で有効にした時だけ動かす
        BuildJobPoller buildJobPoller = new BuildJobPoller(BuildJobPoller.claimFrom(apiClient), buildQueue,
                new ExecutorPollScheduler("minetenant-build-job-poll"), config.pollInterval());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (config.buildJobPollEnabled() && config.hasToken()) {
                buildJobPoller.start();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            buildJobPoller.stop();
            buildQueue.clear();
        });

        // 商品詳細の受信と結果の返信。Honoから毎回最新を取得する(公開GETなのでServer認証は不要)
        PayloadTypeRegistry.playC2S().register(ProductDetailRequest.ID, ProductDetailRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(ProductDetailResponse.ID, ProductDetailResponse.CODEC);
        ProductDetailPacketHandler.register(new HonoProductDetailService(apiClient));

        // 購入要求の受信と結果の返信。Honoの購入APIで確定する
        PayloadTypeRegistry.playC2S().register(PurchaseRequest.ID, PurchaseRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(PurchaseAccepted.ID, PurchaseAccepted.CODEC);
        RetryingPurchase purchase = RetryingPurchase.create(apiClient, config.readTimeout());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> purchase.close());
        PurchasePacketHandler.register(purchase.service(), purchase.controllerTimeout());

        // 店舗markerの右クリック。markerの座標が決まる(#52)までは、開発環境だけtest用の1件を登録する
        StoreMarkerRegistry storeMarkers = new StoreMarkerRegistry();
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            String overworld = "minecraft:overworld";
            storeMarkers.register(new StoreMarker("store-a",
                    new MarkerPosition(overworld, 0, -60, 0),
                    new StorePlot(overworld, -8, -64, -8, 8, -50, 8)));
        }
        // 店舗の成長値の受信と結果の返信。Honoから毎回最新を取得する(公開GETなのでServer認証は不要)。
        // 要求できるのはmarkerが登録済みの店舗だけ。表示(GUI)への接続は別Issue
        PayloadTypeRegistry.playC2S().register(StoreGrowthRequest.ID, StoreGrowthRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(StoreGrowthResponse.ID, StoreGrowthResponse.CODEC);
        StoreGrowthPacketHandler.register(new HonoStoreGrowthService(apiClient), storeMarkers::isRegisteredStore);

        // 今はlogに出すだけ(商品一覧を開くのは別Issue)
        StoreInteractionListener.register(new StoreInteractionHandler(storeMarkers),
                (player, result) -> LOGGER.info("Store marker used: player={}, storeId={}",
                        player.getName().getString(), result.storeId()));

        // Ping を受けたら、受け取った値をそのまま Pong で返す
        ServerPlayNetworking.registerGlobalReceiver(PingPayload.ID, (payload, context) -> {
            LOGGER.info("Received ping: {}", context.player().getName().getString());
            ServerPlayNetworking.send(context.player(), new PongPayload(payload.sentAt()));
        });
    }
}
