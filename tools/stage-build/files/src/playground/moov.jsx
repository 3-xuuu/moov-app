/**
 * Moov: điểm vào RIÊNG của "Sân khấu Khối" (không dùng giao diện trang chủ, thanh menu, addon, đóng gói hay cộng đồng của TurboWarp).
 * `?mode=run` (mặc định `edit`): chỉ chạy xem, không có khối. `?lang=vi` đặt ngôn ngữ.
 */
import './moov-shim';
import {announceReady} from './moov-bridge';
import './import-first';

import React from 'react';
import {compose} from 'redux';

import AppStateHOC from '../lib/app-state-hoc.jsx';
import ErrorBoundaryHOC from '../lib/error-boundary-hoc.jsx';
import GUI from '../containers/gui.jsx';
import render from './app-target';

const params = new URLSearchParams(location.search);
const isPlayerOnly = params.get('mode') === 'run';

const noop = () => {};

const MoovStage = props => (
    <div style={{position: 'fixed', top: 0, right: 0, bottom: 0, left: 0}}>
    <GUI
        {...props}
        menuBarHidden
        canSave={false}
        canUseCloud={false}
        basePath={process.env.ROOT}
        // Không có kho dự án hay kho ảnh trên mạng: dự án đến từ trang cha qua postMessage.
        onStorageInit={noop}
        // TWStateManagerHOC (vòng đời tải dự án theo URL) không dùng ở đây nên không có "project loaded": bộ soạn sẵn sàng ngay khi GUI dựng xong, dự án nạp bằng `moov:load`.
        onVmInit={announceReady}
    />
    </div>
);

const Wrapped = compose(
    AppStateHOC,
    ErrorBoundaryHOC('Moov Stage')
)(MoovStage);

render(<Wrapped isPlayerOnly={isPlayerOnly} />);
