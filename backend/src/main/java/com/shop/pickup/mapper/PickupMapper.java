package com.shop.pickup.mapper;

import com.shop.pickup.domain.PickupRows.Area;
import com.shop.pickup.domain.PickupRows.ClaimMethod;
import com.shop.pickup.domain.PickupRows.CourierLog;
import com.shop.pickup.domain.PickupRows.Event;
import com.shop.pickup.domain.PickupRows.Hist;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Source;
import com.shop.pickup.domain.PickupRows.SourceItem;
import com.shop.pickup.domain.PickupRows.Waybill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/** 회수 쓰기. 잠금 조회는 PickupLocks만 부른다 (순서를 한 곳에서 지키려고) */
@Mapper
public interface PickupMapper {

    // 잠그지 않고 번호만 찾기
    Long findPickupIdOfWaybill(long pickupWaybillId);
    Long findRequestIdOfItem(long pickupRequestItemId);
    Long findCurrentPickupId(long pickupRequestId);
    List<Long> findRequestIdsOfPickup(long pickupId);
    List<Long> findOrderIds(@Param("ids") Collection<Long> requestIds);
    List<Long> findPickupIds(@Param("ids") Collection<Long> requestIds);
    Long findOrderIdOfClaim(String claimNo);

    // lock이 false면 화면 조회용으로 잠그지 않고 읽는다. 잠금: 주문 → 요청 → 요청 상품 → 접수 → 운송장 → 운송장 상품
    List<Long> lockOrders(@Param("ids") Collection<Long> orderIds);
    List<Request> lockRequests(@Param("ids") Collection<Long> requestIds, @Param("lock") boolean lock);
    List<Item> lockItems(@Param("ids") Collection<Long> requestIds, @Param("lock") boolean lock);
    List<Pickup> lockPickups(@Param("ids") Collection<Long> pickupIds, @Param("lock") boolean lock);
    List<Waybill> lockWaybills(@Param("ids") Collection<Long> pickupIds, @Param("lock") boolean lock);
    List<Line> lockLines(@Param("ids") Collection<Long> waybillIds, @Param("lock") boolean lock);

    // 회수 요청 만들기 (주문을 잠근 뒤)
    Source lockSource(String claimNo);
    List<SourceItem> findSourceItems(long claimId);
    int countRequestsOfClaim(long claimId);
    Area findArea(@Param("postalCode") String postalCode, @Param("legalDongCd") String legalDongCd, @Param("dt") LocalDate dt);
    String findCourierCustomerCd(long warehouseId);
    int countPickupsWithKeyPrefix(String prefix);

    int insertRequest(Request r);
    int insertItem(Item r);
    int insertPickup(Pickup r);
    int insertWaybill(Waybill r);
    int insertLine(Line r);
    int insertHist(Hist r);
    int insertEvent(Event r);
    int insertCourierLog(CourierLog r);

    int updateRequest(Request r);
    int updateItem(Item r);
    int updatePickup(Pickup r);
    int updateWaybill(Waybill r);
    int updateLine(Line r);
    int updateCourierLog(CourierLog r);

    List<Event> findEvents(long pickupWaybillId);
    int countDuplicateEvent(Event r);

    int updateClaimPickupMethod(ClaimMethod m);
}
