# Guest 硬解协议 v1/v2

服务为APK UID独占的abstract Unix socket，由GuestAppLauncher提供SPATIAL_CODEC_SOCKET及真实SPATIAL_CODEC_UID，Host和Guest双方检查SO_PEERCRED。最多两连接，每连接独占一个硬件codec；请求失败、断开、15秒空闲及Linux会话停止会释放。线程与监听器由app组合根注入，不用日志或文件名代替协议。媒体负载与平台异常完整文本不写日志；日志仅记录decoder_id、peer_pid、codec、尺寸、实际帧计数和cpu_yuv_copy。

每次建立监听时分配独立地址。地址以启动时注入的环境为准，监听退役后结束所属连接和待交接连接。新会话建立监听可以与旧地址的内核回收重叠。

所有数值使用网络字节序，int32为4字节，int64为8字节。握手为8个int32：magic=0x53434431、version（1或2）、kind（1=AVC、2=HEVC）、width、height、bits=8、fps、csdLength，然后跟csd字节。尺寸范围64..4096×64..2160且必须偶数，fps为1..120，csd最多256KiB；成功回status=0、nameLength及UTF-8实际硬件codec名称。失败回负status并关闭；不能据实例创建成功假定出帧成功。

| 操作 | 请求 | 响应 |
|---|---|---|
| 1 submit | packetLength（0..4MiB）、PTS微秒int64、压缩packet；0长度表示EOS | 0=已接受、2=暂忙；忙时客户端保留原packet重试 |
| 2 receive | waitUs（0..20000） | 2=暂未出帧、4=EOS，或3及frame |
| 3 flush | 无正文 | 0=成功，丢弃待输入及输出并保留连接 |
| 4 close | 无正文 | 0后关闭 |
| 5 keepalive（仅v2） | 无正文 | 0=活动连接续期，不改变codec队列、PTS或帧状态 |

frame为width、height、PTS微秒int64、Android colorRange、colorStandard、colorTransfer、payloadLength，然后跟紧密排列I420的Y、U、V plane。Host由NDK原生函数按真实Image crop/rowStride/pixelStride收拢并验证全部buffer边界，连续plane按行复制，交错chroma使用AArch64向量收拢，Guest验证尺寸/长度；FFmpeg消费者复制到带stride的AVFrame，Chromium源码候选以受生命周期管理的接收内存包裹I420 VideoFrame，尚未完整编译或真机验证。此路径有CPU复制，不能标为Surface零拷贝；frame不携带文件路径、任意codec选项或FD。

Guest FFmpeg后端为h264_spatial/hevc_spatial，使用固定9.0.2源码的正式FFCodec接口及MP4到Annex-B过滤器，支持异步输入/输出、EAGAIN、EOS和flush。只在真实Host硬件配置成功后打开；Moonlight仍需通过测试frame与原GPU renderer判断硬解可用。Main10/HDR与AV1未在本版协议中开放。

Chromium源码候选使用v2及独立VideoDecoder后端，在对象生命周期内每5秒续期，暂停超过15秒也保持连接；停止、销毁或失败时结束续期并释放。握手要求v2，旧服务会在初始化时拒绝，浏览器保留标准软件解码选择，不在播放中假定未协商能力。Host兼容v1的1～4操作，Moonlight消费者保持v1及既有行为；保活不增加两连接上限，失去活动消费者的连接仍在15秒内清理。
