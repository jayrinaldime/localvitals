"""User profile CRUD, avatar upload/processing, multi-watch assignments, and BLE scan/probe APIs."""

from __future__ import annotations

import io
import time
from pathlib import Path
from typing import Annotated

from fastapi import APIRouter, File, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse
from PIL import Image, ImageOps
from sqlalchemy.exc import IntegrityError

from core.ble.discovery import normalize_mac
from core.ble.secret_store import DeviceSecretStore
from core.ble.wearables import UnknownWearableDriverError, WearableDriverRegistry
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, ZEPP_SECRET_PREFIX
from core.db.repository import WatchRepository
from core.queries.device import list_user_assigned_devices, serialize_user_profile
from core.queries.schemas import (
    AssignDeviceRequest,
    AssignedDeviceSummary,
    BleProbeRequest,
    BleProbeResponse,
    BleScanDevice,
    BleScanResponse,
    UnassignDeviceRequest,
    UnassignDeviceResponse,
    UpdateAssignmentRequest,
    UserCreateRequest,
    UserDeleteResponse,
    UserProfileSummary,
    UserUpdateRequest,
)
from web_dashboard.sync_runner import BleOperationService, parse_auth_key_hex

router = APIRouter(prefix="/api/v1", tags=["users"])

MAX_AVATAR_BYTES = 10 * 1024 * 1024  # 10 MB
AVATAR_SIZE = 256


def _get_repo(request: Request) -> WatchRepository:
    return request.app.state.repo  # type: ignore[no-any-return]


def _avatars_dir(request: Request) -> Path:
    d: Path = request.app.state.avatars_dir
    d.mkdir(parents=True, exist_ok=True)
    return d


def _process_avatar_bytes(raw: bytes) -> bytes:
    """Center-crop to 256x256 square WebP and strip all EXIF/GPS metadata."""
    if len(raw) > MAX_AVATAR_BYTES:
        raise HTTPException(status_code=413, detail="Avatar image exceeds 10 MB limit")
    try:
        with Image.open(io.BytesIO(raw)) as img:
            oriented = ImageOps.exif_transpose(img)
            rgb = oriented.convert("RGB")
            cropped = ImageOps.fit(rgb, (AVATAR_SIZE, AVATAR_SIZE), method=Image.Resampling.LANCZOS)
            out = io.BytesIO()
            # Saving fresh RGB pixels without exif= strips all EXIF/GPS metadata
            cropped.save(out, format="WEBP", quality=85, method=4)
            return out.getvalue()
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=422, detail=f"Invalid image file: {exc}") from exc


# ------------------------------------------------------------------
# User Profiles
# ------------------------------------------------------------------


@router.get("/users", response_model=list[UserProfileSummary])
def list_users(request: Request) -> list[UserProfileSummary]:
    repo = _get_repo(request)
    users = repo.list_users()
    with request.app.state.session_factory() as sess:
        return [serialize_user_profile(sess, u) for u in users]


@router.post("/users", response_model=UserProfileSummary, status_code=201)
def create_user(request: Request, body: UserCreateRequest) -> UserProfileSummary:
    repo = _get_repo(request)
    try:
        user = repo.create_user(
            display_name=body.display_name,
            slug=body.slug,
            timezone=body.timezone,
            unit_system=body.unit_system,
            weight_unit=body.weight_unit,
            height_unit=body.height_unit,
            tape_unit=body.tape_unit,
            merge_strategy=body.merge_strategy,
            birth_year=body.birth_year,
            birth_date=body.birth_date,
            sex=body.sex,
            height_cm=body.height_cm,
            is_default=body.is_default,
        )
    except IntegrityError as exc:
        raise HTTPException(
            status_code=409, detail="A profile with that slug already exists."
        ) from exc
    with request.app.state.session_factory() as sess:
        return serialize_user_profile(sess, user)


@router.put("/users/{user_id}", response_model=UserProfileSummary)
def update_user(request: Request, user_id: int, body: UserUpdateRequest) -> UserProfileSummary:
    repo = _get_repo(request)
    kwargs: dict[str, object] = {}
    for field_name in body.model_fields_set:
        kwargs[field_name] = getattr(body, field_name)
    try:
        updated = repo.update_user(user_id, **kwargs)  # type: ignore[arg-type]
    except IntegrityError as exc:
        raise HTTPException(
            status_code=409, detail="A profile with that slug already exists."
        ) from exc
    if updated is None:
        raise HTTPException(status_code=404, detail=f"User {user_id} not found")
    with request.app.state.session_factory() as sess:
        return serialize_user_profile(sess, updated)


@router.patch("/users/{user_id}", response_model=UserProfileSummary)
def patch_user(request: Request, user_id: int, body: UserUpdateRequest) -> UserProfileSummary:
    return update_user(request, user_id, body)


@router.delete("/users/{user_id}", response_model=UserDeleteResponse)
def delete_user(request: Request, user_id: int) -> UserDeleteResponse:
    repo = _get_repo(request)
    deleted, avatar_rel = repo.delete_user(user_id)
    if not deleted:
        raise HTTPException(status_code=404, detail=f"User {user_id} not found")
    if avatar_rel:
        avatar_file = _avatars_dir(request).parent / avatar_rel
        if avatar_file.is_file():
            avatar_file.unlink(missing_ok=True)
    next_default = repo.get_default_user()
    return UserDeleteResponse(
        user_id=user_id,
        deleted=True,
        next_default_user_id=next_default.user_id if next_default else None,
    )


# ------------------------------------------------------------------
# Profile Avatars
# ------------------------------------------------------------------


@router.get("/users/{user_id}/avatar")
def get_user_avatar(request: Request, user_id: int) -> FileResponse:
    repo = _get_repo(request)
    user = repo.get_user(user_id)
    if user is None or not user.avatar_path:
        raise HTTPException(status_code=404, detail="Avatar not found")
    avatar_file = (_avatars_dir(request).parent / user.avatar_path).resolve()
    if not avatar_file.is_file():
        raise HTTPException(status_code=404, detail="Avatar file missing on disk")
    return FileResponse(
        avatar_file,
        media_type="image/webp",
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )


@router.put("/users/{user_id}/avatar", response_model=UserProfileSummary)
async def upload_user_avatar(
    request: Request,
    user_id: int,
    file: Annotated[UploadFile, File()],
) -> UserProfileSummary:
    repo = _get_repo(request)
    user = repo.get_user(user_id)
    if user is None:
        raise HTTPException(status_code=404, detail=f"User {user_id} not found")

    raw = await file.read()
    webp_bytes = _process_avatar_bytes(raw)
    av_dir = _avatars_dir(request)
    dest = av_dir / f"user_{user_id}.webp"
    dest.write_bytes(webp_bytes)

    now_utc = int(time.time())
    updated = repo.update_user(
        user_id,
        avatar_path=f"avatars/user_{user_id}.webp",
        avatar_updated_utc=now_utc,
        now_utc=now_utc,
    )
    assert updated is not None
    with request.app.state.session_factory() as sess:
        return serialize_user_profile(sess, updated)


@router.delete("/users/{user_id}/avatar", response_model=UserProfileSummary)
def delete_user_avatar(request: Request, user_id: int) -> UserProfileSummary:
    repo = _get_repo(request)
    user = repo.get_user(user_id)
    if user is None:
        raise HTTPException(status_code=404, detail=f"User {user_id} not found")
    if user.avatar_path:
        avatar_file = _avatars_dir(request).parent / user.avatar_path
        if avatar_file.is_file():
            avatar_file.unlink(missing_ok=True)
    updated = repo.update_user(user_id, avatar_path=None, avatar_updated_utc=None)
    assert updated is not None
    with request.app.state.session_factory() as sess:
        return serialize_user_profile(sess, updated)


# ------------------------------------------------------------------
# Per-User Watch Assignments & Interactive BLE Ops
# ------------------------------------------------------------------


@router.get("/users/{user_id}/devices", response_model=list[AssignedDeviceSummary])
def list_user_devices(request: Request, user_id: int) -> list[AssignedDeviceSummary]:
    repo = _get_repo(request)
    if repo.get_user(user_id) is None:
        raise HTTPException(status_code=404, detail=f"User {user_id} not found")
    secret_store: DeviceSecretStore | None = getattr(request.app.state, "secret_store", None)
    with request.app.state.session_factory() as sess:
        return list_user_assigned_devices(sess, user_id, secret_store=secret_store)


@router.post("/users/{user_id}/devices", response_model=AssignedDeviceSummary, status_code=201)
async def assign_user_device(
    request: Request,
    user_id: int,
    body: AssignDeviceRequest,
) -> AssignedDeviceSummary:
    repo = _get_repo(request)
    if repo.get_user(user_id) is None:
        raise HTTPException(status_code=404, detail=f"User {user_id} not found")

    mac = normalize_mac(body.device_mac)
    active = repo.get_active_assignment(mac)
    if active is not None and active.user_id != user_id:
        owner = repo.get_user(active.user_id)
        owner_name = owner.display_name if owner else f"user #{active.user_id}"
        raise HTTPException(
            status_code=409,
            detail=f"Watch {mac} is already assigned to '{owner_name}'. Unlink it there first.",
        )

    registry: WearableDriverRegistry = request.app.state.wearable_registry
    try:
        resolved_driver = registry.resolve_driver_id(body.driver_id)
        registry.get(resolved_driver)
    except UnknownWearableDriverError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc

    secret_store: DeviceSecretStore = request.app.state.secret_store
    ble_svc: BleOperationService = request.app.state.ble_service
    if body.auth_key is not None and body.auth_key.strip():
        try:
            key_bytes = parse_auth_key_hex(body.auth_key)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        if body.verify_ble and resolved_driver == DRIVER_ID_ZEPP_HELIO_STRAP:
            verified, verr = await ble_svc.verify_helio_auth_key(
                mac, key_bytes, device_name=body.device_name, os_address=body.os_address
            )
            if not verified:
                raise HTTPException(
                    status_code=502,
                    detail=f"Amazfit Helio Strap authKey verification failed: {verr}",
                )
        secret_store.save_key(mac, key_bytes, prefix=ZEPP_SECRET_PREFIX)

    if body.reset_before_assign and resolved_driver != DRIVER_ID_ZEPP_HELIO_STRAP:
        ok, err = await ble_svc.factory_reset(
            mac, device_name=body.device_name, os_address=body.os_address
        )
        if not ok:
            raise HTTPException(status_code=502, detail=f"BLE factory reset (0xFF) failed: {err}")

    sync_interval = body.sync_interval_minutes
    if sync_interval is None and resolved_driver == DRIVER_ID_ZEPP_HELIO_STRAP:
        sync_interval = 15

    try:
        repo.assign_device(
            mac,
            user_id,
            label=body.label,
            priority=body.priority,
            preferred_roles=body.preferred_roles,
            device_name=body.device_name,
            os_ble_address=body.os_address,
            driver_id=resolved_driver,
            sync_interval_minutes=sync_interval,
        )
    except ValueError as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc

    with request.app.state.session_factory() as sess:
        devices = list_user_assigned_devices(sess, user_id, secret_store=secret_store)
        for d in devices:
            if d.device_mac == mac:
                return d
    raise HTTPException(status_code=500, detail="Assigned device not found after save")


@router.put("/users/{user_id}/devices/{device_mac}", response_model=AssignedDeviceSummary)
def update_user_device(
    request: Request,
    user_id: int,
    device_mac: str,
    body: UpdateAssignmentRequest,
) -> AssignedDeviceSummary:
    repo = _get_repo(request)
    mac = normalize_mac(device_mac)
    active = repo.get_active_assignment(mac)
    if active is None or active.user_id != user_id:
        raise HTTPException(
            status_code=404, detail=f"Watch {mac} is not assigned to user {user_id}"
        )
    kwargs: dict[str, object] = {}
    for field_name in body.model_fields_set:
        kwargs[field_name] = getattr(body, field_name)
    repo.update_assignment(active.assignment_id, **kwargs)  # type: ignore[arg-type]
    secret_store: DeviceSecretStore | None = getattr(request.app.state, "secret_store", None)
    with request.app.state.session_factory() as sess:
        for d in list_user_assigned_devices(sess, user_id, secret_store=secret_store):
            if d.device_mac == mac:
                return d
    raise HTTPException(status_code=404, detail="Device assignment not found")


@router.delete("/users/{user_id}/devices/{device_mac}", response_model=UnassignDeviceResponse)
async def unassign_user_device(
    request: Request,
    user_id: int,
    device_mac: str,
    body: UnassignDeviceRequest | None = None,
) -> UnassignDeviceResponse:
    repo = _get_repo(request)
    mac = normalize_mac(device_mac)
    req_body = body or UnassignDeviceRequest()

    active = repo.get_active_assignment(mac)
    if active is None or active.user_id != user_id:
        raise HTTPException(
            status_code=404, detail=f"Watch {mac} is not assigned to user {user_id}"
        )

    ble_attempted = False
    ble_succeeded = False
    if not req_body.force_without_reset:
        ble_attempted = True
        dev = repo.get_device(mac)
        ble_svc: BleOperationService = request.app.state.ble_service
        ok, err = await ble_svc.factory_reset(
            mac,
            device_name=dev.name if dev else None,
            os_address=dev.os_ble_address if dev else None,
        )
        ble_succeeded = ok
        if not ok:
            return UnassignDeviceResponse(
                device_mac=mac,
                unassigned=False,
                ble_reset_attempted=True,
                ble_reset_succeeded=False,
                requires_force_confirm=True,
                message=(
                    f"Watch {mac} is unreachable over BLE ({err}). "
                    "Confirm to unlink from server without wiping the physical watch."
                ),
            )

    repo.unassign_device(mac, user_id=user_id, archive_device=req_body.archive_device)
    msg = (
        f"Watch {mac} wiped (0xFF) and unlinked. Server health history preserved."
        if ble_succeeded
        else f"Watch {mac} unlinked without BLE reset. Server health history preserved."
    )
    return UnassignDeviceResponse(
        device_mac=mac,
        unassigned=True,
        ble_reset_attempted=ble_attempted,
        ble_reset_succeeded=ble_succeeded,
        requires_force_confirm=False,
        message=msg,
    )


@router.post("/ble/scan", response_model=BleScanResponse)
async def ble_scan(request: Request) -> BleScanResponse:
    repo = _get_repo(request)
    ble_svc: BleOperationService = request.app.state.ble_service
    found = await ble_svc.scan()

    active_assignments = {a.device_mac: a for a in repo.list_all_active_assignments()}
    users_by_id = {u.user_id: u for u in repo.list_users()}

    items: list[BleScanDevice] = []
    for d in found:
        mac = normalize_mac(d.device_mac) if ":" in d.device_mac else d.device_mac
        assignment = active_assignments.get(mac)
        owner = users_by_id.get(assignment.user_id) if assignment else None
        items.append(
            BleScanDevice(
                device_mac=mac,
                os_address=d.os_address,
                name=d.name,
                rssi=d.rssi,
                is_likely_watch=d.is_likely_watch,
                driver_id=d.driver_id,
                assigned_to_user_id=owner.user_id if owner else None,
                assigned_to_display_name=owner.display_name if owner else None,
            )
        )
    return BleScanResponse(devices=items)


@router.post("/ble/probe", response_model=BleProbeResponse)
async def ble_probe(request: Request, body: BleProbeRequest) -> BleProbeResponse:
    ble_svc: BleOperationService = request.app.state.ble_service
    mac = normalize_mac(body.device_mac)
    res = await ble_svc.probe_history(
        mac,
        device_name=body.device_name,
        os_address=body.os_address,
        driver_id=body.driver_id,
    )
    return BleProbeResponse(
        device_mac=mac,
        reachable=res.reachable,
        has_prior_data=res.has_prior_data,
        days_detected=res.days_detected,
        earliest_date=res.earliest_date,
        error=res.error,
    )
