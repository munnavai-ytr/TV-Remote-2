(function () {
  "use strict";

  var LESSONS = window.NEXREMOTE_TUTORIAL_LESSONS || [];
  var CLOSE_URL = "https://appassets.androidplatform.net/assets/tutorial/close";
  var TEAL_HEX = 0x2dd4bf;
  var EMERALD_HEX = 0x34d399;
  var AMBER_HEX = 0xfbbf24;

  var stageWrap = document.getElementById("stage-wrap");
  var canvas = document.getElementById("scene-canvas");
  var labelsLayer = document.getElementById("labels-layer");
  var dragHint = document.getElementById("drag-hint");
  var completionCard = document.getElementById("completion-card");
  var offlineFallback = document.getElementById("offline-fallback");
  var offlineCardsList = document.getElementById("offline-cards-list");
  var captionCard = document.getElementById("caption-card");
  var playerBar = document.getElementById("player-bar");

  var lessonCounterEl = document.getElementById("lesson-counter");
  var loopStatusEl = document.getElementById("loop-status");
  var lessonTitleEl = document.getElementById("lesson-title");
  var lessonCaptionEl = document.getElementById("lesson-caption");
  var loopBarEl = document.getElementById("loop-bar");
  var dotsRowEl = document.getElementById("dots-row");

  var btnPrev = document.getElementById("btn-prev");
  var btnPlayPause = document.getElementById("btn-play-pause");
  var btnNext = document.getElementById("btn-next");
  var btnReplay = document.getElementById("btn-replay");
  var btnRestartAll = document.getElementById("btn-restart-all");
  var btnCloseTutorial = document.getElementById("btn-close-tutorial");

  function toBengaliDigits(num) {
    var digits = ["০", "১", "২", "৩", "৪", "৫", "৬", "৭", "৮", "৯"];
    return String(num)
      .split("")
      .map(function (c) {
        var idx = Number(c);
        return isNaN(idx) ? c : digits[idx];
      })
      .join("");
  }

  function showOfflineFallback() {
    canvas.classList.add("hidden");
    labelsLayer.classList.add("hidden");
    dragHint.classList.add("hidden");
    captionCard.classList.add("hidden");
    playerBar.classList.add("hidden");
    offlineFallback.classList.remove("hidden");

    offlineCardsList.innerHTML = "";
    LESSONS.forEach(function (lesson, i) {
      var card = document.createElement("article");
      card.className = "offline-card";
      var h3 = document.createElement("h3");
      h3.textContent = toBengaliDigits(i + 1) + ". " + lesson.title;
      var p = document.createElement("p");
      p.textContent = lesson.caption;
      card.appendChild(h3);
      card.appendChild(p);
      offlineCardsList.appendChild(card);
    });
  }

  if (typeof window.THREE === "undefined" || LESSONS.length === 0) {
    showOfflineFallback();
    return;
  }

  var THREE = window.THREE;

  // Player state
  var state = {
    lessonIndex: 0,
    playing: true,
    loopIndex: 0, // 0 or 1 (2 loops total)
    elapsedInLoopMs: 0,
    completed: false,
    lastFrameTime: 0,
    rafId: 0
  };

  // Drag orbit state (eases back smoothly on release)
  var orbit = {
    dragging: false,
    pointerId: null,
    lastX: 0,
    lastY: 0,
    targetYaw: 0,
    targetPitch: 0,
    yaw: 0,
    pitch: 0
  };

  var MAX_YAW = THREE.MathUtils.degToRad(35);
  var MAX_PITCH = THREE.MathUtils.degToRad(15);

  // Renderer & Scene
  var renderer = new THREE.WebGLRenderer({
    canvas: canvas,
    antialias: true,
    alpha: true,
    powerPreference: "high-performance"
  });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
  renderer.shadowMap.enabled = false;

  var scene = new THREE.Scene();
  var camera = new THREE.PerspectiveCamera(40, 1, 0.1, 50);

  var ambientLight = new THREE.AmbientLight(0xffffff, 0.88);
  scene.add(ambientLight);

  var keyLight = new THREE.DirectionalLight(0xe0f2fe, 0.72);
  keyLight.position.set(2.5, 4.0, 5.0);
  scene.add(keyLight);

  var rimLight = new THREE.DirectionalLight(TEAL_HEX, 0.45);
  rimLight.position.set(-3.0, -1.5, 3.5);
  scene.add(rimLight);

  var rootPivot = new THREE.Group();
  scene.add(rootPivot);

  var transientGroup = new THREE.Group();
  rootPivot.add(transientGroup);

  // Helpers: rounded shape geometry via THREE.Shape + ExtrudeGeometry (r128 core only)
  function makeRoundedRectShape(w, h, r) {
    var shape = new THREE.Shape();
    var hw = w / 2;
    var hh = h / 2;
    var cr = Math.min(r, hw * 0.48, hh * 0.48);
    shape.moveTo(-hw + cr, -hh);
    shape.lineTo(hw - cr, -hh);
    shape.quadraticCurveTo(hw, -hh, hw, -hh + cr);
    shape.lineTo(hw, hh - cr);
    shape.quadraticCurveTo(hw, hh, hw - cr, hh);
    shape.lineTo(-hw + cr, hh);
    shape.quadraticCurveTo(-hw, hh, -hw, hh - cr);
    shape.lineTo(-hw, -hh + cr);
    shape.quadraticCurveTo(-hw, -hh, -hw + cr, -hh);
    return shape;
  }

  function makeRoundedExtrude(w, h, r, depth, bevel) {
    var shape = makeRoundedRectShape(w, h, r);
    var geo = new THREE.ExtrudeGeometry(shape, {
      depth: depth,
      bevelEnabled: !!bevel,
      bevelSegments: bevel ? 2 : 1,
      steps: 1,
      bevelSize: bevel ? 0.015 : 0,
      bevelThickness: bevel ? 0.015 : 0,
      curveSegments: 10
    });
    geo.center();
    return geo;
  }

  function makeHaloTexture() {
    var c = document.createElement("canvas");
    c.width = 128;
    c.height = 128;
    var ctx = c.getContext("2d");
    var grad = ctx.createRadialGradient(64, 64, 4, 64, 64, 62);
    grad.addColorStop(0, "rgba(45, 212, 191, 0.95)");
    grad.addColorStop(0.35, "rgba(45, 212, 191, 0.45)");
    grad.addColorStop(0.75, "rgba(45, 212, 191, 0.12)");
    grad.addColorStop(1, "rgba(45, 212, 191, 0)");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 128, 128);
    var tex = new THREE.CanvasTexture(c);
    tex.needsUpdate = true;
    return tex;
  }

  function disposeObjectChildren(group) {
    while (group.children.length > 0) {
      var child = group.children[0];
      group.remove(child);
      child.traverse(function (obj) {
        if (obj.geometry) {
          obj.geometry.dispose();
        }
        if (obj.material) {
          if (Array.isArray(obj.material)) {
            obj.material.forEach(function (m) {
              if (m.map) m.map.dispose();
              m.dispose();
            });
          } else {
            if (obj.material.map) obj.material.map.dispose();
            obj.material.dispose();
          }
        }
      });
    }
  }

  // ==================== STYLIZED TV ====================
  var tvGroup = new THREE.Group();
  rootPivot.add(tvGroup);

  var tvBezel = new THREE.Mesh(
    makeRoundedExtrude(2.68, 1.56, 0.08, 0.07, true),
    new THREE.MeshLambertMaterial({ color: 0x101827 })
  );
  tvGroup.add(tvBezel);

  var tvRim = new THREE.Mesh(
    makeRoundedExtrude(2.72, 1.60, 0.09, 0.03, false),
    new THREE.MeshBasicMaterial({ color: 0x1e293b })
  );
  tvRim.position.z = -0.025;
  tvGroup.add(tvRim);

  var tvStandNeck = new THREE.Mesh(
    new THREE.BoxGeometry(0.18, 0.22, 0.06),
    new THREE.MeshLambertMaterial({ color: 0x1e293b })
  );
  tvStandNeck.position.set(0, -0.84, -0.01);
  tvGroup.add(tvStandNeck);

  var tvStandBase = new THREE.Mesh(
    makeRoundedExtrude(0.88, 0.14, 0.04, 0.05, false),
    new THREE.MeshLambertMaterial({ color: 0x172133 })
  );
  tvStandBase.rotation.x = Math.PI / 2;
  tvStandBase.position.set(0, -0.95, 0.04);
  tvGroup.add(tvStandBase);

  // TV Screen CanvasTexture (512 x 300)
  var tvCanvas = document.createElement("canvas");
  tvCanvas.width = 512;
  tvCanvas.height = 300;
  var tvCtx = tvCanvas.getContext("2d");
  var tvTexture = new THREE.CanvasTexture(tvCanvas);
  tvTexture.minFilter = THREE.LinearFilter;
  tvTexture.magFilter = THREE.LinearFilter;

  var tvScreenMesh = new THREE.Mesh(
    new THREE.PlaneGeometry(2.48, 1.40),
    new THREE.MeshBasicMaterial({ map: tvTexture })
  );
  tvScreenMesh.position.z = 0.055;
  tvGroup.add(tvScreenMesh);

  // White Arrow Mouse Cursor Mesh on TV
  function makeCursorGeometry() {
    var s = new THREE.Shape();
    s.moveTo(0, 0);
    s.lineTo(0, -0.15);
    s.lineTo(0.042, -0.112);
    s.lineTo(0.072, -0.175);
    s.lineTo(0.096, -0.163);
    s.lineTo(0.066, -0.102);
    s.lineTo(0.114, -0.098);
    s.closePath();
    return new THREE.ExtrudeGeometry(s, {
      depth: 0.012,
      bevelEnabled: false,
      steps: 1
    });
  }

  var tvCursorMesh = new THREE.Mesh(
    makeCursorGeometry(),
    new THREE.MeshBasicMaterial({ color: 0xffffff })
  );
  tvCursorMesh.position.set(0, 0, 0.075);
  tvGroup.add(tvCursorMesh);

  var tvAnchorTop = new THREE.Object3D();
  tvAnchorTop.position.set(0, 0.85, 0.08);
  tvGroup.add(tvAnchorTop);

  // ==================== STYLIZED PHONE ====================
  var phoneGroup = new THREE.Group();
  rootPivot.add(phoneGroup);

  var phoneGlowRim = new THREE.Mesh(
    makeRoundedExtrude(2.04, 2.74, 0.19, 0.04, false),
    new THREE.MeshBasicMaterial({ color: TEAL_HEX, transparent: true, opacity: 0.55 })
  );
  phoneGlowRim.position.z = -0.025;
  phoneGroup.add(phoneGlowRim);

  var phoneBody = new THREE.Mesh(
    makeRoundedExtrude(1.96, 2.66, 0.17, 0.09, true),
    new THREE.MeshLambertMaterial({ color: 0x0b1220 })
  );
  phoneGroup.add(phoneBody);

  // Touchpad main glass area (left of scroll strip)
  var padMesh = new THREE.Mesh(
    makeRoundedExtrude(1.52, 1.98, 0.08, 0.01, false),
    new THREE.MeshLambertMaterial({ color: 0x131d31 })
  );
  padMesh.position.set(-0.11, 0.08, 0.06);
  phoneGroup.add(padMesh);

  // Right-edge vertical scroll strip + 9 grip lines
  var scrollStripMesh = new THREE.Mesh(
    makeRoundedExtrude(0.20, 1.98, 0.05, 0.012, false),
    new THREE.MeshLambertMaterial({ color: 0x1b2942 })
  );
  scrollStripMesh.position.set(0.79, 0.08, 0.062);
  phoneGroup.add(scrollStripMesh);

  var stripAnchor = new THREE.Object3D();
  stripAnchor.position.set(0.79, 0.45, 0.12);
  phoneGroup.add(stripAnchor);

  for (var g = 0; g < 9; g++) {
    var grip = new THREE.Mesh(
      new THREE.BoxGeometry(0.10, 0.016, 0.008),
      new THREE.MeshBasicMaterial({ color: 0x64748b })
    );
    grip.position.set(0.79, 0.40 - g * 0.10, 0.072);
    phoneGroup.add(grip);
  }

  // Top-left status pill inside phone
  var statusPillBg = new THREE.Mesh(
    makeRoundedExtrude(0.94, 0.16, 0.08, 0.01, false),
    new THREE.MeshBasicMaterial({ color: 0x1e293b })
  );
  statusPillBg.position.set(-0.36, 1.15, 0.068);
  phoneGroup.add(statusPillBg);

  var statusDotMesh = new THREE.Mesh(
    new THREE.CircleGeometry(0.036, 16),
    new THREE.MeshBasicMaterial({ color: EMERALD_HEX })
  );
  statusDotMesh.position.set(-0.74, 1.15, 0.078);
  phoneGroup.add(statusDotMesh);

  var statusPillAnchor = new THREE.Object3D();
  statusPillAnchor.position.set(-0.36, 1.24, 0.12);
  phoneGroup.add(statusPillAnchor);

  // Bottom 8 round dock buttons: Back, Home, Vol-, Vol+, Mute, Play, More, Key
  var DOCK_NAMES = ["Back", "Home", "Vol-", "Vol+", "Mute", "Play", "More", "Keyboard"];
  var dockButtons = [];
  var dockAnchors = [];
  var dockPillBg = new THREE.Mesh(
    makeRoundedExtrude(1.78, 0.26, 0.12, 0.014, false),
    new THREE.MeshBasicMaterial({ color: 0x162238 })
  );
  dockPillBg.position.set(0, -1.07, 0.068);
  phoneGroup.add(dockPillBg);

  for (var db = 0; db < 8; db++) {
    var bx = -0.735 + db * 0.21;
    var btnMat = new THREE.MeshBasicMaterial({ color: 0x334155 });
    var btnMesh = new THREE.Mesh(new THREE.CircleGeometry(0.072, 18), btnMat);
    btnMesh.position.set(bx, -1.07, 0.08);
    phoneGroup.add(btnMesh);
    dockButtons.push(btnMesh);

    var bAnchor = new THREE.Object3D();
    bAnchor.position.set(bx, -1.21, 0.12);
    phoneGroup.add(bAnchor);
    dockAnchors.push(bAnchor);
  }

  // Physical side Volume +/- buttons on phone edge (Lesson 15)
  var volUpSideMesh = new THREE.Mesh(
    new THREE.BoxGeometry(0.05, 0.26, 0.06),
    new THREE.MeshLambertMaterial({ color: 0x475569 })
  );
  volUpSideMesh.position.set(1.00, 0.44, 0);
  phoneGroup.add(volUpSideMesh);

  var volDownSideMesh = new THREE.Mesh(
    new THREE.BoxGeometry(0.05, 0.26, 0.06),
    new THREE.MeshLambertMaterial({ color: 0x475569 })
  );
  volDownSideMesh.position.set(1.00, 0.12, 0);
  phoneGroup.add(volDownSideMesh);

  var sideVolAnchor = new THREE.Object3D();
  sideVolAnchor.position.set(1.08, 0.36, 0.06);
  phoneGroup.add(sideVolAnchor);

  // Keyboard & Special Keys Row overlay (Lessons 11 & 12)
  var keyboardOverlay = new THREE.Group();
  keyboardOverlay.visible = false;
  keyboardOverlay.position.set(0, -0.45, 0.085);
  phoneGroup.add(keyboardOverlay);

  var kbBack = new THREE.Mesh(
    makeRoundedExtrude(1.76, 0.88, 0.06, 0.01, false),
    new THREE.MeshBasicMaterial({ color: 0x0f172a })
  );
  keyboardOverlay.add(kbBack);

  var specialRowBack = new THREE.Mesh(
    makeRoundedExtrude(1.70, 0.17, 0.04, 0.012, false),
    new THREE.MeshBasicMaterial({ color: 0x1e293b })
  );
  specialRowBack.position.set(0, 0.34, 0.01);
  keyboardOverlay.add(specialRowBack);

  var specialKeyMeshes = [];
  for (var sk = 0; sk < 7; sk++) {
    var skMesh = new THREE.Mesh(
      makeRoundedExtrude(0.20, 0.11, 0.025, 0.01, false),
      new THREE.MeshBasicMaterial({ color: 0x334155 })
    );
    skMesh.position.set(-0.69 + sk * 0.23, 0.34, 0.02);
    keyboardOverlay.add(skMesh);
    specialKeyMeshes.push(skMesh);
  }
  var ctrlKeyAnchor = new THREE.Object3D();
  ctrlKeyAnchor.position.set(-0.23, 0.45, 0.08);
  keyboardOverlay.add(ctrlKeyAnchor);

  // Simple keyboard letter tiles (3 rows)
  var keyCharMeshes = [];
  for (var r = 0; r < 3; r++) {
    var cols = r === 2 ? 7 : 9;
    var rowW = cols * 0.17;
    for (var cIdx = 0; cIdx < cols; cIdx++) {
      var kMesh = new THREE.Mesh(
        makeRoundedExtrude(0.14, 0.14, 0.02, 0.008, false),
        new THREE.MeshBasicMaterial({ color: 0x263248 })
      );
      kMesh.position.set(-rowW / 2 + 0.085 + cIdx * 0.17, 0.11 - r * 0.18, 0.014);
      keyboardOverlay.add(kMesh);
      keyCharMeshes.push(kMesh);
    }
  }
  var keyAAnchor = new THREE.Object3D();
  keyAAnchor.position.set(-0.68, -0.07, 0.08);
  keyboardOverlay.add(keyAAnchor);

  // More Sheet overlay (Lesson 14)
  var moreOverlay = new THREE.Group();
  moreOverlay.visible = false;
  moreOverlay.position.set(0, -0.18, 0.09);
  phoneGroup.add(moreOverlay);

  var moreBg = new THREE.Mesh(
    makeRoundedExtrude(1.78, 1.84, 0.10, 0.015, false),
    new THREE.MeshBasicMaterial({ color: 0x111a2b })
  );
  moreOverlay.add(moreBg);

  var moreTiles = [];
  // D-Pad 5 nodes: Up, Down, Left, Right, OK
  var dpadCoords = [
    [0, 0.62],
    [0, 0.14],
    [-0.28, 0.38],
    [0.28, 0.38],
    [0, 0.38]
  ];
  for (var dp = 0; dp < dpadCoords.length; dp++) {
    var dMesh = new THREE.Mesh(
      new THREE.CircleGeometry(0.10, 16),
      new THREE.MeshBasicMaterial({ color: dp === 4 ? TEAL_HEX : 0x26344b })
    );
    dMesh.position.set(dpadCoords[dp][0], dpadCoords[dp][1], 0.02);
    moreOverlay.add(dMesh);
    moreTiles.push(dMesh);
  }
  // Media + Channel + Search/Menu/Power grid (2 rows of 5)
  for (var mr = 0; mr < 2; mr++) {
    for (var mc = 0; mc < 5; mc++) {
      var mMesh = new THREE.Mesh(
        makeRoundedExtrude(0.28, 0.22, 0.04, 0.01, false),
        new THREE.MeshBasicMaterial({ color: 0x223047 })
      );
      mMesh.position.set(-0.62 + mc * 0.31, -0.22 - mr * 0.30, 0.02);
      moreOverlay.add(mMesh);
      moreTiles.push(mMesh);
    }
  }

  // Remote Tab overlay (Lesson 16)
  var remoteOverlay = new THREE.Group();
  remoteOverlay.visible = false;
  remoteOverlay.position.set(0, 0.02, 0.088);
  phoneGroup.add(remoteOverlay);

  var remoteBg = new THREE.Mesh(
    makeRoundedExtrude(1.76, 2.02, 0.09, 0.012, false),
    new THREE.MeshBasicMaterial({ color: 0x0e1726 })
  );
  remoteOverlay.add(remoteBg);

  var remoteButtons = [];
  var remoteCoords = [
    [0, 0.72],
    [0, 0.36],
    [-0.32, 0.14],
    [0.32, 0.14],
    [0, -0.08],
    [0, 0.14],
    [-0.50, -0.42],
    [0, -0.42],
    [0.50, -0.42],
    [-0.42, -0.74],
    [0.42, -0.74]
  ];
  for (var rb = 0; rb < remoteCoords.length; rb++) {
    var rBtn = new THREE.Mesh(
      new THREE.CircleGeometry(rb === 5 ? 0.14 : 0.105, 16),
      new THREE.MeshBasicMaterial({ color: 0x23324a })
    );
    rBtn.position.set(remoteCoords[rb][0], remoteCoords[rb][1], 0.02);
    remoteOverlay.add(rBtn);
    remoteButtons.push(rBtn);
  }
  var remoteAnchor = new THREE.Object3D();
  remoteAnchor.position.set(0, 0.96, 0.12);
  remoteOverlay.add(remoteAnchor);

  // ==================== WIRELESS BEAM ====================
  var beamGroup = new THREE.Group();
  rootPivot.add(beamGroup);
  var beamDots = [];
  for (var bd = 0; bd < 7; bd++) {
    var dot = new THREE.Mesh(
      new THREE.SphereGeometry(0.032, 10, 10),
      new THREE.MeshBasicMaterial({ color: TEAL_HEX, transparent: true, opacity: 0.7 })
    );
    beamGroup.add(dot);
    beamDots.push(dot);
  }

  // ==================== GLOWING FINGERS (UP TO 3) ====================
  var haloTex = makeHaloTexture();
  var fingers = [];
  for (var fIdx = 0; fIdx < 3; fIdx++) {
    var fGroup = new THREE.Group();
    fGroup.visible = false;
    phoneGroup.add(fGroup);

    var tip = new THREE.Mesh(
      new THREE.SphereGeometry(0.068, 16, 12),
      new THREE.MeshBasicMaterial({ color: 0x99f6e4 })
    );
    tip.scale.set(1, 1, 0.55);
    fGroup.add(tip);

    var haloMat = new THREE.SpriteMaterial({
      map: haloTex,
      color: TEAL_HEX,
      transparent: true,
      opacity: 0.9,
      depthWrite: false
    });
    var halo = new THREE.Sprite(haloMat);
    halo.scale.set(0.42, 0.42, 1);
    halo.position.z = 0.02;
    fGroup.add(halo);

    var rippleMat = new THREE.MeshBasicMaterial({
      color: TEAL_HEX,
      transparent: true,
      opacity: 0,
      side: THREE.DoubleSide
    });
    var ripple = new THREE.Mesh(new THREE.RingGeometry(0.07, 0.11, 24), rippleMat);
    ripple.position.z = -0.01;
    fGroup.add(ripple);

    var holdMat = new THREE.MeshBasicMaterial({
      color: EMERALD_HEX,
      transparent: true,
      opacity: 0,
      side: THREE.DoubleSide
    });
    var holdRing = new THREE.Mesh(new THREE.RingGeometry(0.11, 0.145, 24), holdMat);
    holdRing.position.z = -0.005;
    fGroup.add(holdRing);

    var fingerAnchor = new THREE.Object3D();
    fingerAnchor.position.set(0, 0.18, 0.06);
    fGroup.add(fingerAnchor);

    fingers.push({
      group: fGroup,
      tip: tip,
      halo: halo,
      ripple: ripple,
      rippleMat: rippleMat,
      holdRing: holdRing,
      holdMat: holdMat,
      anchor: fingerAnchor
    });
  }

  function setFinger(idx, x, y, pressScale, rippleProgress, holdAlpha) {
    var f = fingers[idx];
    f.group.visible = true;
    f.group.position.set(x, y, 0.11 - (pressScale || 0) * 0.02);
    var s = 1 - (pressScale || 0) * 0.12;
    f.tip.scale.set(s, s, 0.55);
    if (rippleProgress > 0 && rippleProgress < 1) {
      var rScale = 1 + rippleProgress * 2.2;
      f.ripple.scale.set(rScale, rScale, 1);
      f.rippleMat.opacity = (1 - rippleProgress) * 0.85;
    } else {
      f.rippleMat.opacity = 0;
    }
    f.holdMat.opacity = holdAlpha || 0;
  }

  function hideAllFingers() {
    for (var i = 0; i < 3; i++) {
      fingers[i].group.visible = false;
      fingers[i].rippleMat.opacity = 0;
      fingers[i].holdMat.opacity = 0;
    }
  }

  // ==================== HTML CHIP LABELS ====================
  var labelPool = [];
  var activeLabels = [];

  function ensureLabelCount(n) {
    while (labelPool.length < n) {
      var el = document.createElement("div");
      el.className = "chip-3d hidden";
      labelsLayer.appendChild(el);
      labelPool.push(el);
    }
  }

  function clearLabels() {
    activeLabels = [];
    for (var i = 0; i < labelPool.length; i++) {
      labelPool[i].classList.add("hidden");
    }
  }

  function pushLabel(text, anchorObj, isActive, offsetY) {
    activeLabels.push({
      text: text,
      anchor: anchorObj,
      active: !!isActive,
      offsetY: offsetY || 0
    });
  }

  var tmpProj = new THREE.Vector3();
  function updateProjectedLabels() {
    ensureLabelCount(activeLabels.length);
    var w = stageWrap.clientWidth || 1;
    var h = stageWrap.clientHeight || 1;
    for (var i = 0; i < labelPool.length; i++) {
      var el = labelPool[i];
      if (i >= activeLabels.length) {
        el.classList.add("hidden");
        continue;
      }
      var item = activeLabels[i];
      item.anchor.getWorldPosition(tmpProj);
      tmpProj.project(camera);
      if (tmpProj.z > 1) {
        el.classList.add("hidden");
        continue;
      }
      var sx = (tmpProj.x * 0.5 + 0.5) * w;
      var sy = (-tmpProj.y * 0.5 + 0.5) * h + item.offsetY;
      el.textContent = item.text;
      el.classList.remove("hidden");
      if (item.active) el.classList.add("active");
      else el.classList.remove("active");
      el.style.left = sx.toFixed(1) + "px";
      el.style.top = sy.toFixed(1) + "px";
    }
  }

  // ==================== TV SCREEN DRAWING ====================
  var lastTvDrawMs = 0;
  function drawTvScreen(mode, p, params) {
    var now = performance.now();
    if (now - lastTvDrawMs < 28) return; // ~35fps CanvasTexture update for smooth 60fps scene
    lastTvDrawMs = now;

    var ctx = tvCtx;
    var W = 512;
    var H = 300;
    ctx.clearRect(0, 0, W, H);

    // Background gradient
    var grad = ctx.createLinearGradient(0, 0, 0, H);
    grad.addColorStop(0, "#0b1322");
    grad.addColorStop(1, "#070c16");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, W, H);

    // Subtle header bar
    ctx.fillStyle = "rgba(45, 212, 191, 0.10)";
    ctx.fillRect(0, 0, W, 38);
    ctx.fillStyle = "#2dd4bf";
    ctx.font = "bold 16px sans-serif";
    ctx.fillText("NEX TV", 18, 25);

    if (mode === "pairing") {
      ctx.fillStyle = "#e2e8f0";
      ctx.font = "bold 17px sans-serif";
      ctx.fillText("Settings > Remote & accessories", 18, 72);

      // Pair list box
      ctx.fillStyle = "#141f33";
      ctx.fillRect(24, 92, W - 48, 168);
      ctx.strokeStyle = "rgba(45, 212, 191, 0.35)";
      ctx.lineWidth = 2;
      ctx.strokeRect(24, 92, W - 48, 168);

      ctx.fillStyle = "#94a3b8";
      ctx.font = "15px sans-serif";
      ctx.fillText("Add accessory", 42, 124);

      var connected = p > 0.58;
      ctx.fillStyle = connected ? "rgba(52, 211, 153, 0.18)" : "#1e293b";
      ctx.fillRect(40, 142, W - 80, 62);
      ctx.strokeStyle = connected ? "#34d399" : "#334155";
      ctx.strokeRect(40, 142, W - 80, 62);

      ctx.fillStyle = "#ffffff";
      ctx.font = "bold 18px sans-serif";
      ctx.fillText("NexRemote Pro", 86, 178);

      // Status dot
      ctx.beginPath();
      ctx.arc(62, 173, 8, 0, Math.PI * 2);
      ctx.fillStyle = connected ? "#34d399" : "#fbbf24";
      ctx.fill();

      if (connected) {
        ctx.fillStyle = "#34d399";
        ctx.font = "bold 16px sans-serif";
        ctx.fillText("✓ Connected", W - 165, 178);
      } else {
        ctx.fillStyle = "#fbbf24";
        ctx.font = "14px sans-serif";
        ctx.fillText("Searching...", W - 150, 178);
      }
    } else if (mode === "grid") {
      var apps = ["Movies", "YouTube", "Music", "Browser", "Photos", "Settings"];
      var activeIdx = params.activeIdx != null ? params.activeIdx : -1;
      var dragOffset = params.dragOffset || { x: 0, y: 0 };
      for (var i = 0; i < 6; i++) {
        var col = i % 3;
        var row = Math.floor(i / 3);
        var x = 28 + col * 158;
        var y = 62 + row * 110;
        if (i === params.dragIdx) {
          x += dragOffset.x;
          y += dragOffset.y;
        }
        var hl = i === activeIdx;
        ctx.fillStyle = hl ? "rgba(45, 212, 191, 0.25)" : "#152033";
        ctx.fillRect(x, y, 138, 90);
        ctx.strokeStyle = hl ? "#2dd4bf" : "rgba(255,255,255,0.12)";
        ctx.lineWidth = hl ? 3 : 1.5;
        ctx.strokeRect(x, y, 138, 90);
        ctx.fillStyle = hl ? "#2dd4bf" : "#e2e8f0";
        ctx.font = "bold 16px sans-serif";
        ctx.fillText(apps[i], x + 16, y + 52);
      }
      if (params.doubleClickFlash) {
        ctx.fillStyle = "rgba(45, 212, 191, 0.9)";
        ctx.font = "bold 15px sans-serif";
        ctx.fillText("Opened!", 215, 275);
      }
    } else if (mode === "list") {
      var offset = params.scrollOffset || 0;
      ctx.save();
      ctx.beginPath();
      ctx.rect(20, 48, W - 40, H - 62);
      ctx.clip();
      for (var li = 0; li < 12; li++) {
        var iy = 56 + li * 54 - offset;
        ctx.fillStyle = li % 2 === 0 ? "#141f33" : "#111b2c";
        ctx.fillRect(26, iy, W - 52, 44);
        ctx.strokeStyle = "rgba(45, 212, 191, 0.18)";
        ctx.lineWidth = 1;
        ctx.strokeRect(26, iy, W - 52, 44);
        ctx.fillStyle = "#e2e8f0";
        ctx.font = "bold 15px sans-serif";
        ctx.fillText("Channel " + (li + 1) + " · Live Stream", 42, iy + 27);
      }
      ctx.restore();
    } else if (mode === "pages") {
      var pageTitle = params.pageTitle || "Page 1";
      ctx.fillStyle = "#162338";
      ctx.fillRect(28, 58, W - 56, 214);
      ctx.strokeStyle = "#2dd4bf";
      ctx.lineWidth = 2;
      ctx.strokeRect(28, 58, W - 56, 214);
      ctx.fillStyle = "#2dd4bf";
      ctx.font = "bold 26px sans-serif";
      ctx.fillText(pageTitle, 52, 125);
      ctx.fillStyle = "#cbd5e1";
      ctx.font = "16px sans-serif";
      ctx.fillText(params.subtitle || "", 52, 168);
    } else if (mode === "browser_zoom") {
      var zoom = params.zoom || 1.0;
      ctx.save();
      ctx.beginPath();
      ctx.rect(20, 48, W - 40, H - 64);
      ctx.clip();
      ctx.translate(W / 2, H / 2 + 12);
      ctx.scale(zoom, zoom);
      ctx.translate(-W / 2, -(H / 2 + 12));
      ctx.fillStyle = "#162235";
      ctx.fillRect(48, 66, W - 96, 190);
      ctx.fillStyle = "#2dd4bf";
      ctx.fillRect(68, 86, 180, 26);
      ctx.fillStyle = "#e2e8f0";
      ctx.fillRect(68, 126, W - 150, 14);
      ctx.fillRect(68, 150, W - 180, 14);
      ctx.fillRect(68, 174, W - 136, 14);
      ctx.fillStyle = "rgba(45, 212, 191, 0.28)";
      ctx.fillRect(68, 200, 130, 38);
      ctx.restore();
      ctx.fillStyle = "#2dd4bf";
      ctx.font = "bold 15px sans-serif";
      ctx.fillText("Zoom: " + Math.round(zoom * 100) + "%", W - 130, 25);
    } else if (mode === "search") {
      ctx.fillStyle = "#131e31";
      ctx.fillRect(36, 86, W - 72, 58);
      ctx.strokeStyle = "#2dd4bf";
      ctx.lineWidth = 2.5;
      ctx.strokeRect(36, 86, W - 72, 58);
      var txt = params.text || "";
      if (params.selectedAll && txt.length > 0) {
        ctx.fillStyle = "rgba(45, 212, 191, 0.35)";
        ctx.fillRect(50, 98, txt.length * 16 + 12, 34);
      }
      ctx.fillStyle = "#ffffff";
      ctx.font = "bold 24px monospace";
      ctx.fillText(txt + (Math.floor(p * 6) % 2 === 0 ? "|" : ""), 56, 123);
      ctx.fillStyle = "#94a3b8";
      ctx.font = "15px sans-serif";
      ctx.fillText(params.hint || "English Keyboard Search", 38, 182);
    } else if (mode === "media_osd") {
      // Movie player frame
      ctx.fillStyle = "#121c2e";
      ctx.fillRect(28, 56, W - 56, 152);
      ctx.fillStyle = params.isPlaying === false ? "#94a3b8" : "#2dd4bf";
      ctx.font = "bold 22px sans-serif";
      ctx.fillText(params.statusText || "Playing Video ▶", 48, 132);
      if (params.subBadge) {
        ctx.fillStyle = "#fbbf24";
        ctx.font = "bold 16px sans-serif";
        ctx.fillText(params.subBadge, 48, 170);
      }

      // Volume OSD bar at bottom
      ctx.fillStyle = "#17253b";
      ctx.fillRect(48, 224, W - 96, 42);
      ctx.strokeStyle = "rgba(45, 212, 191, 0.45)";
      ctx.lineWidth = 1.5;
      ctx.strokeRect(48, 224, W - 96, 42);

      var vol = params.muted ? 0 : (params.volume != null ? params.volume : 0.55);
      ctx.fillStyle = params.muted ? "#fb7185" : "#2dd4bf";
      ctx.font = "bold 15px sans-serif";
      ctx.fillText(params.muted ? "MUTE" : "VOL " + Math.round(vol * 100), 64, 250);
      ctx.fillStyle = "#0b1220";
      ctx.fillRect(145, 238, 285, 14);
      ctx.fillStyle = params.muted ? "#fb7185" : "#2dd4bf";
      ctx.fillRect(145, 238, 285 * Math.max(0, Math.min(1, vol)), 14);
    }

    tvTexture.needsUpdate = true;
  }

  // ==================== LESSON ANIMATION EVALUATOR ====================
  function mapPadToTv(px, py) {
    // Pad center roughly (-0.11, 0.08), span ~ (-0.82..0.60, -0.82..0.98)
    var nx = (px + 0.11) / 0.72;
    var ny = (py - 0.08) / 0.90;
    return {
      x: THREE.MathUtils.clamp(nx * 1.12, -1.12, 1.05),
      y: THREE.MathUtils.clamp(ny * 0.56, -0.56, 0.56)
    };
  }

  function resetAllVisualHighlights() {
    hideAllFingers();
    keyboardOverlay.visible = false;
    moreOverlay.visible = false;
    remoteOverlay.visible = false;
    tvCursorMesh.visible = true;
    statusDotMesh.material.color.setHex(EMERALD_HEX);
    volUpSideMesh.material.color.setHex(0x475569);
    volDownSideMesh.material.color.setHex(0x475569);
    volUpSideMesh.position.x = 1.0;
    volDownSideMesh.position.x = 1.0;

    for (var i = 0; i < dockButtons.length; i++) {
      dockButtons[i].material.color.setHex(0x334155);
      dockButtons[i].scale.set(1, 1, 1);
    }
    for (var s = 0; s < specialKeyMeshes.length; s++) {
      specialKeyMeshes[s].material.color.setHex(0x334155);
    }
    for (var k = 0; k < keyCharMeshes.length; k++) {
      keyCharMeshes[k].material.color.setHex(0x263248);
    }
    for (var m = 0; m < moreTiles.length; m++) {
      moreTiles[m].material.color.setHex(m === 4 ? TEAL_HEX : 0x26344b);
    }
    for (var r = 0; r < remoteButtons.length; r++) {
      remoteButtons[r].material.color.setHex(0x23324a);
    }
    clearLabels();
  }

  function animateLesson(lessonId, p) {
    resetAllVisualHighlights();

    // Update soft wireless beam pulse
    var tvPos = tvGroup.position;
    var phPos = phoneGroup.position;
    for (var b = 0; b < beamDots.length; b++) {
      var frac = ((b / beamDots.length) + p * 1.6) % 1;
      beamDots[b].position.set(
        THREE.MathUtils.lerp(phPos.x, tvPos.x, frac),
        THREE.MathUtils.lerp(phPos.y + 0.5, tvPos.y - 0.5, frac),
        THREE.MathUtils.lerp(phPos.z, tvPos.z, frac) + Math.sin(frac * Math.PI) * 0.25
      );
      beamDots[b].material.opacity = lessonId === "pair" && p < 0.55 ? 0.25 : 0.72 * Math.sin(frac * Math.PI);
    }

    if (lessonId === "pair") {
      tvCursorMesh.visible = false;
      var connected = p > 0.58;
      statusDotMesh.material.color.setHex(connected ? EMERALD_HEX : AMBER_HEX);
      drawTvScreen("pairing", p, {});
      pushLabel("Make phone visible", statusPillAnchor, !connected, -6);
      pushLabel(connected ? "Connected ✓" : "Pairing...", tvAnchorTop, connected, 0);
      // Animated wave pulse via transientGroup rings would recreate; use existing fingers' ripple softly on status pill
      if (!connected) {
        var rProg = (p * 3) % 1;
        setFinger(0, -0.36, 1.15, 0.3, rProg, 0);
      }
      return;
    }

    if (lessonId === "cursor") {
      // Curve path: slow start, fast sweep
      var eased = p < 0.5 ? p * p * 1.4 : 0.35 + (p - 0.5) * 1.3;
      var px = -0.58 + Math.min(1, eased) * 0.92;
      var py = -0.35 + Math.sin(eased * Math.PI * 1.3) * 0.65;
      setFinger(0, px, py, 0.4, 0, 0);
      var tvPt = mapPadToTv(px, py);
      tvCursorMesh.position.set(tvPt.x, tvPt.y, 0.075);
      drawTvScreen("grid", p, { activeIdx: -1 });
      return;
    }

    if (lessonId === "tap_click") {
      var tap1 = p < 0.48;
      var px = tap1 ? -0.30 : 0.15;
      var py = tap1 ? 0.22 : 0.22;
      var sub = tap1 ? p / 0.48 : (p - 0.48) / 0.52;
      var tapRipple = sub > 0.25 ? Math.min(1, (sub - 0.25) / 0.55) : 0;
      setFinger(0, px, py, sub < 0.35 ? 0.9 : 0.1, tapRipple, 0);
      var tvPt = mapPadToTv(px, py);
      tvCursorMesh.position.set(tvPt.x, tvPt.y, 0.075);
      drawTvScreen("grid", p, {
        activeIdx: tap1 ? (sub > 0.28 ? 0 : -1) : (sub > 0.28 ? 1 : -1),
        doubleClickFlash: !tap1 && sub > 0.45
      });
      pushLabel(tap1 ? "Tap = Click" : "Double Tap", fingers[0].anchor, true, -6);
      return;
    }

    if (lessonId === "hold_drag") {
      // 0..0.38 hold fills ring, 0.38..0.9 moves across
      var startX = -0.55;
      var startY = 0.25;
      var moveP = p < 0.38 ? 0 : Math.min(1, (p - 0.38) / 0.52);
      var px = startX + moveP * 0.85;
      var py = startY - moveP * 0.42;
      var holdAlpha = p < 0.38 ? Math.min(1, p / 0.32) : 0.9;
      setFinger(0, px, py, 1.0, p > 0.36 && p < 0.46 ? (p - 0.36) * 10 : 0, holdAlpha);
      var tvPt = mapPadToTv(px, py);
      tvCursorMesh.position.set(tvPt.x, tvPt.y, 0.075);
      drawTvScreen("grid", p, {
        activeIdx: p > 0.35 ? 0 : -1,
        dragIdx: 0,
        dragOffset: { x: moveP * 240, y: moveP * 90 }
      });
      pushLabel(p < 0.38 ? "Hold..." : "Drag", fingers[0].anchor, p >= 0.38, -6);
      return;
    }

    if (lessonId === "two_finger_scroll") {
      tvCursorMesh.visible = false;
      var dragEnd = 0.65;
      var fy = p < dragEnd ? 0.52 - (p / dragEnd) * 0.95 : -0.43;
      if (p < dragEnd) {
        setFinger(0, -0.26, fy, 0.6, 0, 0);
        setFinger(1, 0.02, fy, 0.6, 0, 0);
      }
      var scrollAmt = p < dragEnd ? (p / dragEnd) * 180 : 180 + Math.sin(((p - dragEnd) / 0.35) * (Math.PI / 2)) * 85;
      drawTvScreen("list", p, { scrollOffset: scrollAmt });
      if (p < dragEnd) {
        pushLabel("2-Finger Scroll", fingers[0].anchor, true, -6);
      } else {
        pushLabel("Momentum...", tvAnchorTop, true, 0);
      }
      return;
    }

    if (lessonId === "scroll_strip") {
      tvCursorMesh.visible = false;
      var fy = 0.62 - Math.sin(p * Math.PI) * 1.05;
      setFinger(0, 0.79, fy, 0.6, 0, 0);
      drawTvScreen("list", p, { scrollOffset: Math.sin(p * Math.PI) * 240 });
      pushLabel("Scroll Strip", stripAnchor, true, -6);
      return;
    }

    if (lessonId === "right_click") {
      var rip = p > 0.25 ? Math.min(1, (p - 0.25) / 0.6) : 0;
      setFinger(0, -0.25, 0.12, p < 0.4 ? 0.9 : 0, rip, 0);
      setFinger(1, 0.03, 0.12, p < 0.4 ? 0.9 : 0, rip, 0);
      tvCursorMesh.position.set(0.2, 0.0, 0.075);
      drawTvScreen("pages", p, {
        pageTitle: p > 0.36 ? "Page 1" : "Page 2",
        subtitle: p > 0.36 ? "Returned via Back (Right Click)" : "Showing details page..."
      });
      pushLabel("2-Finger Tap = Back", fingers[0].anchor, p > 0.3, -6);
      return;
    }

    if (lessonId === "three_finger") {
      tvCursorMesh.visible = false;
      var seg = Math.floor(p * 4); // 0: tap, 1: left (Back), 2: right (Forward), 3: up (Home)
      var sub = (p * 4) % 1;
      var cx = -0.14;
      var cy = 0.08;
      var rip = 0;
      var label = "3-Finger Tap = Middle Click";
      var pageTitle = "Page 2";
      var subtitle = "Middle click opens tab";
      if (seg === 1) {
        cx = 0.10 - sub * 0.56;
        label = "Swipe Left = Back";
        pageTitle = "Page 1";
        subtitle = "Navigated Back";
      } else if (seg === 2) {
        cx = -0.46 + sub * 0.56;
        label = "Swipe Right = Forward";
        pageTitle = "Page 2";
        subtitle = "Navigated Forward";
      } else if (seg === 3) {
        cy = -0.22 + sub * 0.65;
        label = "Swipe Up = Home";
        pageTitle = "Home Screen";
        subtitle = "Returned to TV Home";
      } else {
        rip = sub > 0.3 ? Math.min(1, (sub - 0.3) / 0.55) : 0;
      }
      setFinger(0, cx - 0.22, cy, 0.7, rip, 0);
      setFinger(1, cx, cy + 0.04, 0.7, rip, 0);
      setFinger(2, cx + 0.22, cy, 0.7, rip, 0);
      drawTvScreen("pages", p, { pageTitle: pageTitle, subtitle: subtitle });
      pushLabel(label, fingers[1].anchor, true, -8);
      return;
    }

    if (lessonId === "pinch_zoom") {
      tvCursorMesh.visible = false;
      var spread = p < 0.55 ? (p / 0.55) : (1 - (p - 0.55) / 0.45);
      var dx = 0.12 + spread * 0.38;
      setFinger(0, -0.11 - dx, 0.10, 0.6, 0, 0);
      setFinger(1, -0.11 + dx, 0.10, 0.6, 0, 0);
      drawTvScreen("browser_zoom", p, { zoom: 0.9 + spread * 0.75 });
      pushLabel(p < 0.55 ? "Pinch Out = Zoom In" : "Pinch In = Zoom Out", fingers[1].anchor, true, -6);
      return;
    }

    if (lessonId === "tap_and_drag") {
      var dragP = p < 0.32 ? 0 : Math.min(1, (p - 0.32) / 0.58);
      var px = -0.52 + dragP * 0.85;
      var py = 0.24 - dragP * 0.44;
      var tap1Rip = p < 0.22 ? Math.min(1, p / 0.20) : 0;
      setFinger(0, px, py, p < 0.22 ? 0.9 : 1.0, tap1Rip, p > 0.28 ? 0.85 : 0);
      var tvPt = mapPadToTv(px, py);
      tvCursorMesh.position.set(tvPt.x, tvPt.y, 0.075);
      drawTvScreen("grid", p, {
        activeIdx: p > 0.26 ? 0 : -1,
        dragIdx: 0,
        dragOffset: { x: dragP * 240, y: dragP * 90 }
      });
      pushLabel(p < 0.28 ? "Tap, then Touch Again" : "Drag!", fingers[0].anchor, p >= 0.28, -6);
      return;
    }

    if (lessonId === "keyboard_toggle") {
      tvCursorMesh.visible = false;
      var kbOpen = p > 0.22 && p < 0.86;
      keyboardOverlay.visible = kbOpen;
      dockButtons[7].material.color.setHex(TEAL_HEX);
      dockButtons[7].scale.set(1.22, 1.22, 1);

      var word = "netflix";
      var typedCount = kbOpen ? Math.min(word.length, Math.floor(((p - 0.24) / 0.55) * (word.length + 1))) : 0;
      if (kbOpen && typedCount > 0) {
        keyCharMeshes[(typedCount * 5) % keyCharMeshes.length].material.color.setHex(TEAL_HEX);
      }
      drawTvScreen("search", p, {
        text: word.slice(0, typedCount),
        hint: "English ASCII Keyboard Mode"
      });
      pushLabel("Keyboard", dockAnchors[7], true, 6);
      return;
    }

    if (lessonId === "special_keys") {
      tvCursorMesh.visible = false;
      keyboardOverlay.visible = true;
      dockButtons[7].material.color.setHex(TEAL_HEX);
      var ctrlArmed = p > 0.2 && p < 0.72;
      var pressedA = p >= 0.55;
      if (ctrlArmed) {
        specialKeyMeshes[2].material.color.setHex(TEAL_HEX); // Ctrl highlighted
      }
      if (pressedA && p < 0.82) {
        keyCharMeshes[9].material.color.setHex(TEAL_HEX); // 'a' key
      }
      drawTvScreen("search", p, {
        text: "nexremote",
        selectedAll: pressedA,
        hint: pressedA ? "Ctrl + A (Select All!)" : "Tap Ctrl, then 'a'"
      });
      pushLabel("Ctrl", ctrlKeyAnchor, ctrlArmed, -4);
      if (pressedA) pushLabel("A", keyAAnchor, true, -4);
      return;
    }

    if (lessonId === "dock_buttons") {
      tvCursorMesh.visible = false;
      var idx = Math.min(7, Math.floor(p * 8));
      dockButtons[idx].material.color.setHex(TEAL_HEX);
      dockButtons[idx].scale.set(1.28, 1.28, 1);
      var volLevel = 0.45;
      if (idx === 2) volLevel = 0.30;
      if (idx === 3) volLevel = 0.78;
      drawTvScreen("media_osd", p, {
        volume: volLevel,
        muted: idx === 4,
        isPlaying: idx !== 5,
        statusText: idx === 5 ? "Play / Pause ⏯" : "Dock Button: " + DOCK_NAMES[idx]
      });
      pushLabel(DOCK_NAMES[idx], dockAnchors[idx], true, 8);
      return;
    }

    if (lessonId === "more_sheet") {
      tvCursorMesh.visible = false;
      moreOverlay.visible = true;
      dockButtons[6].material.color.setHex(TEAL_HEX);
      var tileIdx = Math.min(moreTiles.length - 1, Math.floor(p * moreTiles.length));
      moreTiles[tileIdx].material.color.setHex(TEAL_HEX);
      var labels = ["Up", "Down", "Left", "Right", "OK", "Prev", "Rew", "FF", "Next", "Stop", "CH+", "CH-", "Search", "Menu", "Power"];
      drawTvScreen("media_osd", p, {
        volume: 0.62,
        statusText: "More Controls: " + (labels[tileIdx] || "OK"),
        subBadge: "D-Pad · Media · Channel · Power"
      });
      pushLabel("More: " + (labels[tileIdx] || "OK"), dockAnchors[6], true, 8);
      return;
    }

    if (lessonId === "phone_volume_keys") {
      tvCursorMesh.visible = false;
      var upPhase = p < 0.5;
      var press = Math.sin(((p * 4) % 1) * Math.PI);
      if (upPhase) {
        volUpSideMesh.material.color.setHex(TEAL_HEX);
        volUpSideMesh.position.x = 1.0 - press * 0.02;
      } else {
        volDownSideMesh.material.color.setHex(TEAL_HEX);
        volDownSideMesh.position.x = 1.0 - press * 0.02;
      }
      var vol = upPhase ? 0.35 + (p / 0.5) * 0.55 : 0.90 - ((p - 0.5) / 0.5) * 0.55;
      drawTvScreen("media_osd", p, {
        volume: vol,
        statusText: upPhase ? "Phone Vol + Pressed" : "Phone Vol - Pressed"
      });
      pushLabel(upPhase ? "Phone Vol +" : "Phone Vol -", sideVolAnchor, true, 0);
      return;
    }

    if (lessonId === "remote_tab") {
      tvCursorMesh.visible = false;
      remoteOverlay.visible = true;
      var rIdx = Math.min(remoteButtons.length - 1, Math.floor(p * remoteButtons.length));
      remoteButtons[rIdx].material.color.setHex(TEAL_HEX);
      drawTvScreen("media_osd", p, {
        volume: 0.65,
        statusText: "Remote Tab Active",
        subBadge: "Connected via Persistent Bluetooth"
      });
      pushLabel("Remote Tab", remoteAnchor, true, -6);
      return;
    }
  }

  // ==================== LAYOUT & RESIZE ====================
  function updateLayout() {
    var w = stageWrap.clientWidth || 1;
    var h = stageWrap.clientHeight || 1;
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();

    var isLandscape = w > h * 1.08;
    if (isLandscape) {
      phoneGroup.position.set(-1.38, -0.06, 0.25);
      phoneGroup.rotation.set(-0.28, 0.16, 0);
      phoneGroup.scale.set(0.84, 0.84, 0.84);

      tvGroup.position.set(1.25, 0.08, -0.15);
      tvGroup.rotation.set(0.03, -0.16, 0);
      tvGroup.scale.set(0.95, 0.95, 0.95);

      camera.position.set(0, 0.05, 4.45);
    } else {
      tvGroup.position.set(0, 1.02, -0.22);
      tvGroup.rotation.set(0.08, 0, 0);
      tvGroup.scale.set(0.96, 0.96, 0.96);

      phoneGroup.position.set(0, -1.08, 0.34);
      phoneGroup.rotation.set(-0.34, 0, 0);
      phoneGroup.scale.set(0.90, 0.90, 0.90);

      camera.position.set(0, 0.02, 5.45);
    }
    camera.lookAt(0, 0, 0);
  }

  window.addEventListener("resize", updateLayout);
  updateLayout();

  // ==================== ONE-FINGER DRAG ROTATION ====================
  canvas.addEventListener("pointerdown", function (e) {
    orbit.dragging = true;
    orbit.pointerId = e.pointerId;
    orbit.lastX = e.clientX;
    orbit.lastY = e.clientY;
    try {
      canvas.setPointerCapture(e.pointerId);
    } catch (_err) {}
  });

  canvas.addEventListener("pointermove", function (e) {
    if (!orbit.dragging || e.pointerId !== orbit.pointerId) return;
    var dx = e.clientX - orbit.lastX;
    var dy = e.clientY - orbit.lastY;
    orbit.lastX = e.clientX;
    orbit.lastY = e.clientY;
    orbit.targetYaw = THREE.MathUtils.clamp(orbit.targetYaw + dx * 0.0055, -MAX_YAW, MAX_YAW);
    orbit.targetPitch = THREE.MathUtils.clamp(orbit.targetPitch + dy * 0.004, -MAX_PITCH, MAX_PITCH);
  });

  function endOrbitDrag(e) {
    if (!orbit.dragging) return;
    if (e && e.pointerId !== undefined && e.pointerId !== orbit.pointerId) return;
    orbit.dragging = false;
    orbit.pointerId = null;
    orbit.targetYaw = 0;
    orbit.targetPitch = 0;
  }

  canvas.addEventListener("pointerup", endOrbitDrag);
  canvas.addEventListener("pointercancel", endOrbitDrag);

  // ==================== PLAYER CONTROLS ====================
  function buildDots() {
    dotsRowEl.innerHTML = "";
    LESSONS.forEach(function (_lesson, idx) {
      var dot = document.createElement("button");
      dot.type = "button";
      dot.className = "dot-btn";
      dot.setAttribute("aria-label", "Lesson " + (idx + 1));
      dot.addEventListener("click", function () {
        selectLesson(idx, true);
      });
      dotsRowEl.appendChild(dot);
    });
  }

  function updatePlayerChrome() {
    var lesson = LESSONS[state.lessonIndex];
    lessonCounterEl.textContent =
      toBengaliDigits(state.lessonIndex + 1) + " / " + toBengaliDigits(LESSONS.length);
    loopStatusEl.textContent = "লুপ " + toBengaliDigits(state.loopIndex + 1) + "/২";
    lessonTitleEl.textContent = lesson.title;
    lessonCaptionEl.textContent = lesson.caption;

    btnPrev.disabled = state.lessonIndex === 0;
    btnNext.disabled = state.lessonIndex === LESSONS.length - 1;
    btnPlayPause.textContent = state.playing ? "⏸ থামান" : "▶ চালান";

    var dots = dotsRowEl.children;
    for (var i = 0; i < dots.length; i++) {
      dots[i].classList.toggle("active", i === state.lessonIndex);
      dots[i].classList.toggle("done", i < state.lessonIndex);
    }

    var progressPct =
      ((state.loopIndex + state.elapsedInLoopMs / lesson.durationMs) / 2) * 100;
    loopBarEl.style.width = Math.min(100, Math.max(0, progressPct)).toFixed(1) + "%";
  }

  function selectLesson(idx, keepPlayState) {
    disposeObjectChildren(transientGroup);
    state.lessonIndex = Math.max(0, Math.min(LESSONS.length - 1, idx));
    state.loopIndex = 0;
    state.elapsedInLoopMs = 0;
    state.completed = false;
    completionCard.classList.add("hidden");
    if (keepPlayState === false) {
      state.playing = false;
    }
    lastTvDrawMs = 0;
    animateLesson(LESSONS[state.lessonIndex].id, 0);
    updatePlayerChrome();
  }

  btnPrev.addEventListener("click", function () {
    if (state.lessonIndex > 0) {
      selectLesson(state.lessonIndex - 1, true);
    }
  });

  btnNext.addEventListener("click", function () {
    if (state.lessonIndex < LESSONS.length - 1) {
      selectLesson(state.lessonIndex + 1, true);
    }
  });

  btnPlayPause.addEventListener("click", function () {
    if (state.completed) {
      selectLesson(0, true);
      state.playing = true;
      updatePlayerChrome();
      return;
    }
    state.playing = !state.playing;
    updatePlayerChrome();
  });

  btnReplay.addEventListener("click", function () {
    state.playing = true;
    selectLesson(state.lessonIndex, true);
  });

  btnRestartAll.addEventListener("click", function () {
    state.playing = true;
    selectLesson(0, true);
  });

  btnCloseTutorial.addEventListener("click", function () {
    window.location.href = CLOSE_URL;
  });

  // ==================== RENDER LOOP ====================
  function tick(now) {
    if (document.hidden) {
      state.rafId = 0;
      return;
    }
    state.rafId = window.requestAnimationFrame(tick);

    if (!state.lastFrameTime) state.lastFrameTime = now;
    var dt = Math.min(64, Math.max(0, now - state.lastFrameTime));
    state.lastFrameTime = now;

    // Ease scene rotation back smoothly when released
    var ease = orbit.dragging ? 0.35 : 0.12;
    orbit.yaw += (orbit.targetYaw - orbit.yaw) * ease;
    orbit.pitch += (orbit.targetPitch - orbit.pitch) * ease;
    rootPivot.rotation.y = orbit.yaw;
    rootPivot.rotation.x = orbit.pitch;

    var lesson = LESSONS[state.lessonIndex];
    if (state.playing && !state.completed) {
      state.elapsedInLoopMs += dt;
      if (state.elapsedInLoopMs >= lesson.durationMs) {
        state.elapsedInLoopMs -= lesson.durationMs;
        state.loopIndex += 1;
        if (state.loopIndex >= 2) {
          if (state.lessonIndex < LESSONS.length - 1) {
            selectLesson(state.lessonIndex + 1, true);
            lesson = LESSONS[state.lessonIndex];
          } else {
            state.loopIndex = 1;
            state.elapsedInLoopMs = lesson.durationMs;
            state.playing = false;
            state.completed = true;
            completionCard.classList.remove("hidden");
          }
        }
      }
      var p = Math.min(1, state.elapsedInLoopMs / lesson.durationMs);
      animateLesson(lesson.id, p);
      updatePlayerChrome();
    }

    renderer.render(scene, camera);
    updateProjectedLabels();
  }

  function startRenderLoop() {
    if (!state.rafId && !document.hidden) {
      state.lastFrameTime = 0;
      state.rafId = window.requestAnimationFrame(tick);
    }
  }

  document.addEventListener("visibilitychange", function () {
    if (document.hidden) {
      if (state.rafId) {
        window.cancelAnimationFrame(state.rafId);
        state.rafId = 0;
      }
    } else {
      startRenderLoop();
    }
  });

  window.addEventListener("beforeunload", function () {
    if (state.rafId) window.cancelAnimationFrame(state.rafId);
    disposeObjectChildren(rootPivot);
    tvTexture.dispose();
    haloTex.dispose();
    renderer.dispose();
  });

  buildDots();
  selectLesson(0, true);
  startRenderLoop();
})();
