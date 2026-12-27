#pragma once
// Build-completion overlay (NOT part of upstream LibertyDroid): the public repository
// omits include/rex/ppc/ entirely. This header provides the full recompiled PPCContext
// and the global PPCFunc type from XenonRecomp's XenonUtils, using the codegen config
// (same memory ranges the runtime compiles with). Consumers: rex/system/xmemory.h,
// thread_state.h, function_dispatcher.h (PPCFunc / ::PPCContext).
#ifndef PPC_CONTEXT_H_INCLUDED
#include "../../../../../ppc_iv/ppc_config.h"
#include "../../../../../third_party/XenonRecomp/XenonUtils/ppc_context.h"
#endif
